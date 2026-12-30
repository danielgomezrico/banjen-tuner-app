import { CAST } from './cast';
import { TURN, contactsOf, createCat, smooth } from './cat-motion';
import { moveCat, type Pose } from './cat-rig';
import { strokesAround } from './samba';
import type { Reading } from './story/clock';
import type { Draw, Measured } from './story/drawing';
import { LEFT, NUT, STRINGS, sag, straight, type Load } from './wire';
import { wobbleAt } from './wobble';

const STEP = 22;
const XS = Array.from({ length: Math.ceil((NUT - LEFT) / STEP) + 1 }, (_, i) => Math.min(NUT, LEFT + i * STEP));
const TURNS = ['first', 'second', 'third'];
const REACH = 27;
/** A foot on a string holds it still that far to each side. */
const FOOT = 58;
/** How far the cat pulls the string down before it is tuned. */
const SLACK = 62;
const IN_TUNE = ['play', 'rest'];
/** Degrees the bird bows until its beak is on the skin of its tamborim. */
const BOW = 40;
/** How each stroke of the pandeiro turns it, in degrees: thumb closed and open, tips, slap. */
const TILTS: Record<string, number> = { t: 5, T: 11, j: -4, s: 16 };
const PANDEIRO = { x: 1272, y: 262 };
/** The slot of touch.mp3 with the top string before anyone tuned it. */
const SOUR_NOTE = 7;
/** The cue that lights each string, thinnest first, in `play` and `rest`. */
const NOTES = ['high', 'b', 'g', 'd'];

/** What the phone and the words of a step do together, in units of the scene and pixels alike. */
const FLOAT = 5;
/** The middle of the phone, over its foot. */
const HEART = 130;
const ALOFT = ['hush', 'match', 'play'];
/** The waves leave the phone at its edge and are gone at the ears of the cat. */
const WAVE = { near: 92, far: 214, way: 0.3, half: 0.5 };
const PHONE = CAST.phone.pile.x;

type Pluck = { at: number; x: number; size: number };

/** Goes to 1 on a cue with a bounce past it. */
const spring = (beats: number) => (beats <= 0 ? 0 : 1 - Math.exp(-3.2 * beats) * Math.cos(beats * 7));
const pathOf = (points: number[][]) => `M${points.map(([x, y]) => `${x} ${y.toFixed(1)}`).join('L')}`;

/** Draws the strings, what they carry, and the peg, from the story's clock alone. */
export function drawBanjo(): Draw {
  return ({ story, clock, score, isCalm }) => {
    const controller = new AbortController();
    const { signal } = controller;
    const scene = story.querySelector<SVGSVGElement>('.scene')!;
    const all = <T extends Element>(name: string) => [...scene.querySelectorAll<SVGElement & T>(name)];
    const one = (name: string) => all(name)[0];
    const strings = STRINGS.map((_, i) => one(`[data-string="${i}"]`)).map((el) => ({ el, lines: [...el.querySelectorAll('.line-of')], color: el.querySelector('.in-colour')!, blur: el.querySelector('.blur')! }));
    const tones = all('.tone');
    const riders = all('[data-ride]').map((el) => ({ el, actor: el.closest('[data-actor]')! }));
    const [speaks, double] = ['.speaks', '.double'].map(one);
    const waves = all('.waves path');
    const captions = new Map([...story.querySelectorAll<HTMLElement>('.step')].map((el) => [el.dataset.stepId, el.querySelector<HTMLElement>('.caption')!]));
    const twoAsOne = captions.get('match')!.querySelector<HTMLElement>('[data-words]')!;
    const noteNames = [...story.querySelectorAll<HTMLElement>('.note-name')].reverse();
    const pegs = all('.peg-ear');
    const [post, needle] = ['.peg-post', '.needle'].map(one);
    const catAt = one('[data-actor="cat"]');
    const drawCat = moveCat(catAt);
    const cat = createCat();
    const tags = all('.folds');
    const discs = all('.disc');
    const turn = one('.turn');
    const buttons = [...story.querySelectorAll<HTMLElement>('button[data-of]')];
    let placedAt = -Infinity;
    /** The camera moves slowly, and measuring costs a layout: twice a second is enough. */
    function placeButtons(now: number) {
      if (now - placedAt < 0.5) return;
      placedAt = now;
      const frame = story.getBoundingClientRect();
      const boxes = buttons.map(({ dataset }) => discs[Number(dataset.of)].getBoundingClientRect());
      buttons.forEach((button, i) => {
        const { left, top, width, height } = boxes[i];
        Object.assign(button.style, { left: `${left - frame.left}px`, top: `${top - frame.top}px`, width: `${width}px`, height: `${height}px` });
      });
    }
    /** Once the visitor has played, nobody has to ask again. */
    let hasPlayed = false;
    const screenLines = all('.screen-line');
    const [beaten, pecks, pandeiro] = ['.beaten', '.pecks', '.pandeiro'].map(one);
    const cues = new Set<string>();
    const plucks: (Pluck | undefined)[] = STRINGS.map(() => undefined);

    const held = clock.seenThrough((total) => (isCalm() ? score.paceOf(clock.step()).loopFrom - 0.5 : total));
    const seen: Reading = {
      ...held,
      since: (cue) => (cues.add(cue), held.since(cue)),
      pulse: (cue, fade) => (cues.add(cue), held.pulse(cue, fade)),
    };

    /** How far the string still is from the note of the phone: 1 to 0. */
    const apart = () => 1 - TURNS.reduce((sum, cue) => sum + smooth(seen.since(cue) / TURN) * 0.28, 0) - 0.16 * smooth(seen.since('one') / 0.25);

    /** Beats since a step began in which the string still gives way as it did in the last one. */
    const SETTLES = 0.5;
    let weightBefore = 0;
    let weight = 0;
    /** How hard the cat pulls the top string down, by step. */
    function weightOf(step: string) {
      if (step === 'cover') return 10 + ['low', 'mid', 'high', 'top'].reduce((sum, cue) => sum + 13 * seen.pulse(cue, 1), 0);
      if (step === 'sour') return 10 + 34 * spring(seen.since('sour')) + 16 * seen.pulse('worse', 1.6) * Math.cos(seen.since('worse') * 14);
      if (step === 'pile') return 24;
      if (step === 'hush') return SLACK + 36 * Math.exp(-2 * Math.max(0, held.total())) * Math.cos(Math.max(0, held.total()) * 6);
      if (step === 'match') return SLACK * apart();
      if (step === 'play') return 30 * seen.pulse('leap', 3) * Math.cos(Math.max(0, seen.since('leap')) * 9);
      return 4;
    }
    function phoneOn(step: string): Load[] {
      if (step !== 'pile') return [];
      const slips = ['account', 'trial', 'update'].reduce((sum, cue) => sum + 11 * spring(seen.since(cue)), 0);
      return [{ x: PHONE, weight: 18 * spring(seen.since('phone')) + slips + 18 * seen.pulse('groan', 3) * Math.cos(seen.since('groan') * 12) }];
    }
    let pose: Pose;
    let loads: Load[] = [];
    /** The cat first: the string hangs from wherever it stands. */
    function placeCat(step: string) {
      weight = weightBefore + (weightOf(step) - weightBefore) * smooth(held.total() / SETTLES);
      const others = phoneOn(step);
      const under = (at: number) => (x: number) => straight(0, x) + sag(x, [{ x: at, weight }, ...others]);
      pose = cat.pose(step, seen, under);
      loads = [{ x: pose.x, weight }, ...others];
      const ground = under(pose.x);
      drawCat(pose, (x) => ground(pose.x) - ground(pose.x + x));
      catAt.setAttribute('transform', `translate(${pose.x.toFixed(1)} ${(ground(pose.x) - pose.lift).toFixed(1)})`);
      return under;
    }

    const ringing = (cue: string, size: number, fade: number) => (seen.since(cue) < 0 ? 0 : size * Math.exp(-seen.since(cue) / fade));
    /** 1 on a stroke that counts, less on the light ones between, gone before the next. */
    function strummed(step: string) {
      const stroke = strokesAround(step, 'banjo', held.beat());
      return stroke ? (stroke.stroke === 'X' ? 1 : 0.45) * Math.exp(-3.5 * stroke.since) : 0;
    }
    /** In the last step the strings play themselves, low to high, each time it repeats: 1 on the note, then fading. */
    function demonstrated(string: number) {
      const cue = NOTES[string];
      return seen.since(cue) < 0 ? 0 : Math.exp(-1.4 * held.sinceLast(cue));
    }
    /** How far each string swings, by step. */
    function swingOf(step: string, string: number): number {
      if (step === 'cover') return ringing(['top', 'high', 'mid', 'low'][string], 9, 1.4) + 6 * strummed(step);
      if (step === 'sour') {
        const chord = ringing('strum', 6, 0.8) + ringing('again', 6, 0.8);
        return string ? chord : chord + ringing('sour', 26, 1.8) + ringing('worse', 24, 2.2);
      }
      if (step === 'pile') return ringing('phone', 12, 0.7) + ringing('groan', 16, 1.4);
      if (step === 'match' && !string) return seen.since('pluck') < 0 ? 0 : 30 * wobbleAt(held.total()) * (seen.since('one') < 0 ? 1 : 0.45 * Math.exp(-Math.max(0, seen.since('one') - 1) / 2) + 0.12);
      if (step === 'play') {
        return ringing(NOTES[string], 15, 1) * (seen.since('hold') < 0 ? 1 : Math.exp(-5 * seen.since('hold'))) + ringing('leap', 24, 1.4) + 10 * strummed(step);
      }
      if (step === 'rest') return demonstrated(string) * 15 + (string ? 0 : ringing('away', 20, 0.7));
      return 0;
    }

    const colourOf = (step: string, string: number) => {
      if (step === 'rest') return 1;
      if (step === 'play') return smooth(seen.since(NOTES[string]) * 5);
      if (step === 'match' && !string) return smooth(seen.since('one') * 6);
      return 0;
    };

    /** The drum in the sky is the surdo, the bird has a tamborim, and a pandeiro drops in and shakes itself. */
    function drawRoda(step: string) {
      const beat = held.beat();
      if (step === 'cover') seen.since('bird');
      if (step === 'cover' || step === 'play') seen.since('surdo');
      const surdo = strokesAround(step, 'surdo', beat);
      const push = surdo ? (surdo.stroke === 'X' ? 0.05 : 0.018) * Math.exp(-5 * surdo.since) * Math.cos(surdo.since * 9) : 0;
      beaten.setAttribute('transform', `scale(${(1 + push).toFixed(4)})`);

      const tap = strokesAround(step, 'tamborim', beat);
      const bow = tap ? Math.max(Math.exp(-14 * tap.since), smooth(1 - tap.until / 0.14)) : 0;
      pecks.setAttribute('transform', `rotate(${(BOW * bow).toFixed(1)})`);

      if (step !== 'play') return;
      const shake = strokesAround(step, 'pandeiro', beat)!;
      const here = spring(seen.since('pandeiro') + 0.75);
      const tilt = shake.stroke === '.' ? 0 : TILTS[shake.stroke] * Math.exp(-7 * shake.since) * Math.cos(shake.since * 12);
      pandeiro.setAttribute('transform', `translate(${(PANDEIRO.x + (1 - here) * 620).toFixed(1)} ${(PANDEIRO.y - (1 - here) * 300 + Math.abs(tilt) * 0.7).toFixed(1)}) rotate(${(tilt + (1 - here) * 40).toFixed(1)})`);
    }

    /** How hard the phone speaks right now, 0 to 1. */
    function voiceOf(step: string) {
      const loudest = (cues: string[], fade: number) => Math.max(...cues.map((cue) => seen.pulse(cue, fade)));
      if (step === 'pile') return loudest(['account', 'trial', 'update'], 2.2);
      if (step === 'hush') return loudest(['tone'], 4);
      if (step === 'match') return loudest(['pluck', 'one'], 4);
      return step === 'play' && seen.since('hold') < 0 ? loudest(NOTES, 2.2) : 0;
    }
    /** How much of its sound is in the air, and in which colour. */
    function soundOf(step: string) {
      if (step === 'hush') return { loud: smooth(seen.since('tone') * 3), color: STRINGS[0].color };
      if (step === 'match') return { loud: seen.since('pluck') < 0 ? 1 : seen.since('one') < 0 ? 0.25 + 0.75 * wobbleAt(held.total()) : 1, color: STRINGS[0].color };
      const last = step === 'play' ? NOTES.findIndex((cue) => seen.since(cue) >= 0) : -1;
      return last >= 0 ? { loud: 1 - smooth(seen.since('hold') / 1.2), color: STRINGS[last].color } : { loud: 0, color: '' };
    }
    /** The phone and the words next to it are one voice: they float, swell and see double together. */
    function speak(step: string) {
      const still = isCalm();
      const lift = still || !ALOFT.includes(step) ? 0 : FLOAT * Math.sin((held.total() * Math.PI) / 4);
      const voice = still ? 0 : voiceOf(step);
      speaks.setAttribute('transform', `translate(0 ${(lift - HEART).toFixed(1)}) scale(${(1 + 0.07 * voice).toFixed(3)}) translate(0 ${HEART})`);
      const caption = captions.get(step);
      if (caption) caption.style.transform = `translateY(${lift.toFixed(1)}px) scale(${(1 + 0.035 * voice).toFixed(3)})`;

      const gap = step === 'match' ? apart() * (0.6 + 0.4 * wobbleAt(held.total())) : 0;
      twoAsOne.style.setProperty('--apart', gap.toFixed(3));
      double.setAttribute('opacity', gap > 0.01 ? '1' : '0');
      double.setAttribute('transform', `translate(${(-26 * gap).toFixed(1)} ${(lift + 14 * gap).toFixed(1)})`);

      noteNames.forEach((name, i) => {
        const since = step === 'play' ? seen.since(NOTES[i]) : -1;
        name.style.setProperty('--lit', smooth(since * 5).toFixed(2));
        name.style.setProperty('--hop', since < 0 || still ? '0' : seen.pulse(NOTES[i], 2.2).toFixed(3));
      });

      const { loud, color } = soundOf(step);
      const from = CAST.phone.hush;
      waves.forEach((wave, i) => {
        const along = still ? (i + 0.5) / waves.length : (((held.total() / 3 + i / waves.length) % 1) + 1) % 1;
        const far = WAVE.near + (WAVE.far - WAVE.near) * along;
        const at = (angle: number) => `${(from.x + 16 + Math.cos(angle) * far).toFixed(1)} ${(from.y - HEART + lift + Math.sin(angle) * far).toFixed(1)}`;
        wave.setAttribute('d', `M${at(WAVE.way - WAVE.half)}A${far.toFixed(1)} ${far.toFixed(1)} 0 0 1 ${at(WAVE.way + WAVE.half)}`);
        wave.setAttribute('stroke', color || 'none');
        wave.setAttribute('stroke-width', (9 - 4 * along).toFixed(1));
        wave.setAttribute('opacity', (loud * Math.sin(Math.PI * Math.min(1, along * 1.02))).toFixed(2));
      });
    }

    function draw() {
      const step = held.step();
      drawRoda(step);
      speak(step);
      placeCat(step);
      const now = performance.now() / 1000;
      const seconds = held.total() * score.beat;
      strings.forEach(({ lines, color, blur }, i) => {
        const base = (x: number) => straight(i, x) + (i ? 0 : sag(x, loads));
        const pluck = plucks[i];
        const since = pluck ? now - pluck.at : 9;
        const own = pluck && since < 1.6 ? pluck.size * Math.exp(-3.4 * since) : 0;
        const swing = swingOf(step, i);
        const { waves } = STRINGS[i];
        const mode = (x: number) => Math.sin((Math.PI * waves * (x - LEFT)) / (NUT - LEFT));
        const bend = (x: number) => Math.exp(-(((x - (pluck?.x ?? 0)) / 260) ** 2)) * Math.cos(since * 60);
        const shake = isCalm() ? 0 : Math.cos(seconds * Math.PI * 2 * (9 + i * 1.3));
        const free = (x: number) => (i ? 1 : loads.reduce((left, load) => left * (1 - Math.exp(-(((x - load.x) / FOOT) ** 2))), 1));
        const d = pathOf(XS.map((x) => [x, base(x) + mode(x) * free(x) * swing * shake + bend(x) * own]));
        lines.forEach((line) => line.setAttribute('d', d));
        color.setAttribute('opacity', colourOf(step, i).toFixed(2));
        const edge = (side: number) => XS.map((x) => [x, base(x) + side * Math.abs(mode(x)) * free(x) * swing]);
        blur.setAttribute('d', swing > 0.6 ? `${pathOf(edge(1))}L${pathOf(edge(-1).reverse()).slice(1)}Z` : '');
      });

      const heard = step === 'hush' ? smooth(seen.since('tone') / 2.5) : step === 'match' ? 1 - smooth(seen.since('one') * 4) : 0;
      const [from, to] = [PHONE + (LEFT - PHONE) * heard, PHONE + (NUT - PHONE) * heard];
      const held0 = step === 'match' ? [LEFT, NUT] : [from, to];
      tones.forEach((line) => line.setAttribute('d', step === 'match' || heard ? pathOf(held0.map((x) => [x, straight(0, x)])) : ''));
      tones[0].setAttribute('opacity', (0.22 + 0.08 * held.sway(2)).toFixed(2));
      tones[1].setAttribute('opacity', step === 'match' ? heard.toFixed(2) : '1');
      if (step === 'match' && seen.since('one') > 0) tones[0].setAttribute('opacity', (0.25 + 0.6 * seen.pulse('one', 5)).toFixed(2));

      const isOne = step === 'match' ? seen.since('one') : -1;
      if (step === 'match') tags.forEach((tag) => tag.setAttribute('opacity', (1 - smooth(isOne * 3)).toFixed(2)));
      for (const { el, actor } of riders) {
        const x = Number(el.dataset.at?.split(' ').find((mark) => mark.startsWith(`${step}:`))?.split(':')[1] ?? 1040);
        const flies = actor.getAttribute('data-actor') === 'bird' && step === 'sour' && seen.since('flee') > 0;
        const isAloft = actor.getAttribute('data-actor') === 'phone' && step !== 'pile';
        el.setAttribute('transform', `translate(0 ${flies || isAloft ? 0 : sag(x, loads).toFixed(1)})`);
      }

      const turned = step === 'match' ? TURNS.reduce((sum, cue) => sum + smooth(seen.since(cue) / TURN), 0) : 0;
      const slip = step === 'sour' ? smooth(seen.since('sour') / 0.8) * 3 : 0;
      const angle = turned * 80 - slip * 180;
      post.setAttribute('transform', `rotate(${angle.toFixed(1)})`);
      const ear = `scale(${(0.36 + 0.64 * Math.abs(Math.cos((angle * Math.PI) / 180))).toFixed(3)} 1)`;
      pegs.forEach((peg) => peg.setAttribute('transform', ear));
      discs.forEach((disc, i) => {
        const pluck = plucks[i];
        const pushed = Math.max(step === 'rest' ? demonstrated(i) : 0, pluck ? Math.exp(-5 * (now - pluck.at)) : 0);
        disc.setAttribute('transform', `scale(${(1 + (isCalm() ? 0 : 0.32 * pushed)).toFixed(3)})`);
      });
      turn.style.opacity = hasPlayed ? '0' : '1';
      if (step === 'rest') placeButtons(now);
      if (step === 'pile') {
        const nervous = Math.sin(held.total() * 9) * 26 + Math.sin(held.total() * 23.7) * 22 + seen.pulse('update', 2) * 55 * Math.sin(held.total() * 31);
        needle.setAttribute('transform', `rotate(${isCalm() ? 30 : nervous.toFixed(1)})`);
      }
      screenLines.forEach((line, i) => {
        const lit = step === 'match' ? Number(!i) : step === 'hush' ? (i ? 0 : smooth(seen.since('tap') * 8)) : step === 'play' ? colourOf('play', i) * (seen.since('hold') < 0 ? 1 : 0.4) : 0;
        line.setAttribute('stroke-width', (4 + lit * 6).toFixed(1));
        line.setAttribute('opacity', (0.55 + lit * 0.45).toFixed(2));
      });
    }

    let raf = 0;
    function loop() {
      raf = requestAnimationFrame(loop);
      draw();
    }
    function setPresent(present: boolean) {
      cancelAnimationFrame(raf);
      if (present) raf = requestAnimationFrame(loop);
    }

    function stringAt(clientX: number, clientY: number) {
      const at = new DOMPoint(clientX, clientY).matrixTransform(scene.getScreenCTM()!.inverse());
      const gaps = STRINGS.map((_, i) => Math.abs(at.y - straight(i, at.x) - (i ? 0 : sag(at.x, loads))));
      const nearest = gaps.indexOf(Math.min(...gaps));
      return gaps[nearest] < REACH && at.x < NUT ? { string: nearest, x: at.x } : undefined;
    }
    const pluck = (string: number, x: number, size: number) => (plucks[string] = { at: performance.now() / 1000, x, size });

    // A mouse passing by only brushes the strings: they move, without a sound.
    let over: number | undefined;
    story.addEventListener('pointermove', ({ clientX, clientY, pointerType, buttons }) => {
      if (pointerType !== 'mouse' || buttons || isCalm()) return;
      const found = stringAt(clientX, clientY);
      if (found && found.string !== over) pluck(found.string, found.x, 7);
      over = found?.string;
    }, { signal });

    setPresent(true);
    return {
      show(_, jump) {
        cat.enter(jump);
        weightBefore = jump ? weightOf(held.step()) : weight;
      },
      setPresent,
      touchAt(x, y) {
        const found = stringAt(x, y);
        if (!found) return;
        const sour = !found.string && !IN_TUNE.includes(held.step()) && !(held.step() === 'match' && held.since('one') > 0) && held.step() !== 'cover';
        return { note: sour ? SOUR_NOTE : found.string, squash: () => {
          hasPlayed ||= held.step() === 'rest';
          pluck(found.string, found.x, sour ? 26 : 18);
        } };
      },
      async settle() {
        draw();
      },
      measure(step): Measured {
        cues.clear();
        draw();
        const box = (selector: string) => one(selector).getBoundingClientRect();
        const contacts = contactsOf(step, (beat) => clock.seenThrough(() => beat), placeCat(step));
        const hats = { sour: 'hat', pile: 'groan' }[step];
        return {
          late: contacts.map(({ cue, beat }) => ({ cue, ms: Math.round((beat - score.beatOf(step, cue)) * score.beat * 1000) })),
          drawn: [...cues],
          placed: [
            ...contacts.map(({ cue }) => ({ cue, box: box('[data-actor="cat"] .tilt') })),
            ...(hats ? [{ cue: hats, box: box('[data-part="hat"]') }] : []),
            ...(step === 'match' ? TURNS.map((cue) => ({ cue, box: box('.peg-ear') })) : []),
          ],
          idle: [2, 4, 8],
        };
      },
      clear() {
        controller.abort();
        cancelAnimationFrame(raf);
      },
    };
  };
}
