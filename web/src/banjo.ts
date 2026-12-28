import type { Reading } from './story/clock';
import type { Draw, Measured } from './story/drawing';
import { LEFT, NUT, STRINGS, sag, straight, type Load } from './wire';
import { wobbleAt } from './wobble';

const STEP = 22;
const XS = Array.from({ length: Math.ceil((NUT - LEFT) / STEP) + 1 }, (_, i) => Math.min(NUT, LEFT + i * STEP));
/** Beats a turn of the peg takes. */
const TURN = 0.6;
const TURNS = ['first', 'second', 'third'];
const REACH = 27;
/** A foot on a string holds it still that far to each side. */
const FOOT = 58;
/** How far the cat and the phone each pull the string down before it is tuned. */
const SLACK = 40;
const IN_TUNE = ['play', 'rest'];
/** The slot of touch.mp3 with the top string before anyone tuned it. */
const SOUR_NOTE = 7;

type Pluck = { at: number; x: number; size: number };

const smooth = (p: number) => (p <= 0 ? 0 : p >= 1 ? 1 : p * p * (3 - 2 * p));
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
    const pegs = all('.peg-ear');
    const [post, needle] = ['.peg-post', '.needle'].map(one);
    const hands = all('.hand-turns');
    const screenLines = all('.screen-line');
    const cues = new Set<string>();
    const plucks: (Pluck | undefined)[] = STRINGS.map(() => undefined);

    const held = clock.seenThrough((total) => (isCalm() ? score.loopFrom - 0.5 : total));
    const seen: Reading = {
      ...held,
      since: (cue) => (cues.add(cue), held.since(cue)),
      pulse: (cue, fade) => (cues.add(cue), held.pulse(cue, fade)),
    };

    /** Weight on the top string, by step. */
    function loadsOf(step: string): Load[] {
      if (step === 'cover') return [{ x: 1040, weight: 10 + ['low', 'mid', 'high', 'top'].reduce((sum, cue) => sum + 13 * seen.pulse(cue, 1), 0) }];
      if (step === 'sour') return [{ x: 1010, weight: 10 + 34 * spring(seen.since('sour')) + 16 * seen.pulse('worse', 1.6) * Math.cos(seen.since('worse') * 14) }];
      if (step === 'pile') {
        const slips = ['account', 'ad', 'mic', 'trial', 'update'].reduce((sum, cue) => sum + 7 * spring(seen.since(cue)), 0);
        return [
          { x: 880, weight: 24 },
          { x: 1095, weight: 18 * spring(seen.since('phone')) + slips + 18 * seen.pulse('groan', 3) * Math.cos(seen.since('groan') * 12) },
        ];
      }
      if (step === 'hush') return [{ x: 880, weight: SLACK }, { x: 1095, weight: SLACK + 36 * Math.exp(-2 * Math.max(0, held.total())) * Math.cos(Math.max(0, held.total()) * 6) }];
      if (step === 'match') {
        const slack = 1 - TURNS.reduce((sum, cue) => sum + smooth(seen.since(cue) / TURN) * 0.28, 0) - 0.16 * smooth(seen.since('one') / 0.25);
        return [{ x: 880, weight: SLACK * slack }, { x: 1095, weight: SLACK * slack }];
      }
      if (step === 'play') return [{ x: 945, weight: 30 * seen.pulse('leap', 3) * Math.cos(Math.max(0, seen.since('leap')) * 9) }];
      return [{ x: 1000, weight: 4 }];
    }

    const ringing = (cue: string, size: number, fade: number) => (seen.since(cue) < 0 ? 0 : size * Math.exp(-seen.since(cue) / fade));
    /** How far each string swings, by step. */
    function swingOf(step: string, string: number): number {
      if (step === 'cover') return ringing(['top', 'high', 'mid', 'low'][string], 9, 1.4);
      if (step === 'sour') {
        const chord = ringing('strum', 6, 0.8) + ringing('again', 6, 0.8);
        return string ? chord : chord + ringing('sour', 26, 1.8) + ringing('worse', 24, 2.2);
      }
      if (step === 'pile') return ringing('phone', 12, 0.7) + ringing('groan', 16, 1.4);
      if (step === 'match' && !string) return seen.since('pluck') < 0 ? 0 : 30 * wobbleAt(held.total()) * (seen.since('one') < 0 ? 1 : 0.45 * Math.exp(-Math.max(0, seen.since('one') - 1) / 2) + 0.12);
      if (step === 'play') {
        const beat = held.beat();
        const roll = beat < score.loopFrom ? 0 : 8 * Math.exp(-3 * ((beat * 2 + string) % 4) / 2);
        return ringing(['high', 'b', 'g', 'd'][string], 15, 1) * (seen.since('hold') < 0 ? 1 : Math.exp(-5 * seen.since('hold'))) + ringing('leap', 24, 1.4) + roll;
      }
      if (step === 'rest' && !string) return ringing('last', 8, 2);
      return 0;
    }

    const colourOf = (step: string, string: number) => {
      if (step === 'rest') return 1;
      if (step === 'play') return smooth(seen.since(['high', 'b', 'g', 'd'][string]) * 5);
      if (step === 'match' && !string) return smooth(seen.since('one') * 6);
      return 0;
    };

    function draw() {
      const step = held.step();
      const loads = loadsOf(step);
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
      const [from, to] = [1095 + (LEFT - 1095) * heard, 1095 + (NUT - 1095) * Math.min(1, heard * 4)];
      const held0 = step === 'match' ? [LEFT, NUT] : [from, to];
      tones.forEach((line) => line.setAttribute('d', step === 'match' || heard ? pathOf(held0.map((x) => [x, straight(0, x)])) : ''));
      tones[0].setAttribute('opacity', (0.22 + 0.08 * held.sway(2)).toFixed(2));
      tones[1].setAttribute('opacity', step === 'match' ? heard.toFixed(2) : '1');
      if (step === 'match' && seen.since('one') > 0) tones[0].setAttribute('opacity', (0.25 + 0.6 * seen.pulse('one', 5)).toFixed(2));

      for (const { el, actor } of riders) {
        const x = Number(el.dataset.at?.split(' ').find((mark) => mark.startsWith(`${step}:`))?.split(':')[1] ?? 1040);
        const flies = actor.getAttribute('data-actor') === 'bird' && step === 'sour' && seen.since('flee') > 0;
        el.setAttribute('transform', `translate(0 ${flies ? 0 : sag(x, loads).toFixed(1)})`);
      }

      const turned = step === 'match' ? TURNS.reduce((sum, cue) => sum + smooth(seen.since(cue) / TURN), 0) : 0;
      const slip = step === 'sour' ? smooth(seen.since('sour') / 0.8) * 3 : 0;
      const angle = turned * 80 - slip * 180;
      post.setAttribute('transform', `rotate(${angle.toFixed(1)})`);
      const ear = `scale(${(0.36 + 0.64 * Math.abs(Math.cos((angle * Math.PI) / 180))).toFixed(3)} 1)`;
      pegs.forEach((peg) => peg.setAttribute('transform', ear));
      if (step === 'match') {
        const wrist = TURNS.reduce((sum, cue) => {
          const since = seen.since(cue);
          return sum + (since < 0 ? 0 : smooth(since / TURN) - smooth((since - TURN - 0.15) / 0.5));
        }, 0);
        const here = smooth((held.total() - 1.2) / 0.9) - smooth((seen.since('one') - 0.6) / 1.2);
        const place = `translate(${((1 - here) * 260).toFixed(1)} ${((1 - here) * -420).toFixed(1)}) rotate(${(-24 + wrist * 48).toFixed(1)})`;
        hands.forEach((hand) => hand.setAttribute('transform', place));
      }
      if (step === 'pile') {
        const nervous = Math.sin(held.total() * 9) * 26 + Math.sin(held.total() * 23.7) * 22 + seen.pulse('needle', 2) * 55 * Math.sin(held.total() * 31);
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
      const loads = loadsOf(held.step());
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
      show: () => draw(),
      setPresent,
      touchAt(x, y) {
        const found = stringAt(x, y);
        if (!found) return;
        const sour = !found.string && !IN_TUNE.includes(held.step()) && !(held.step() === 'match' && held.since('one') > 0) && held.step() !== 'cover';
        return { note: sour ? SOUR_NOTE : found.string, squash: () => pluck(found.string, found.x, sour ? 26 : 18) };
      },
      async settle() {
        draw();
      },
      measure(step): Measured {
        cues.clear();
        draw();
        const pegBox = pegs[0].getBoundingClientRect();
        return {
          // Every position is computed from the clock on the frame it is shown, so nothing here can start late.
          late: [],
          drawn: [...cues],
          placed: step === 'match' ? TURNS.map((cue) => ({ cue, box: pegBox })) : [],
          idle: [],
        };
      },
      clear() {
        controller.abort();
        cancelAnimationFrame(raf);
      },
    };
  };
}
