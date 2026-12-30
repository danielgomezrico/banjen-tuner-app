import { banjoOn, bodyOf, type Pose } from './cat-rig';
import { strokesAround } from './samba';
import type { Reading } from './story/clock';

/** `via`: walks there first, for whoever comes from further than the step before. */
type Way = { x: number; how: 'walk' | 'hop'; from: number; until: number; via?: number };
/** Where the cat stands in each step and how it gets there, in beats. What it plays or taps on the way in waits for `until`. */
const WAYS: Record<string, Way> = {
  cover: { x: 1040, how: 'walk', from: 0, until: 1 },
  sour: { x: 1010, how: 'hop', from: 0.15, until: 0.75 },
  pile: { x: 1118, how: 'walk', from: 0, until: 0.95 },
  hush: { x: 1118, how: 'walk', from: 0, until: 0.8 },
  match: { x: 1118, how: 'walk', from: 0, until: 0.8 },
  play: { x: 1088, how: 'hop', from: 4.9, until: 5.5, via: 1118 },
  rest: { x: 1088, how: 'walk', from: 0, until: 1 },
};
export const [COVER_AT, PLAYS_AT] = [WAYS.cover.x, WAYS.play.x];
/** Beats the body takes to go from what it did in the last step to what it does in this one. */
const BLEND: Record<string, number> = { sour: 0.6, rest: 1.6 };
const STRIDE = 40;
const CLOSER = 48;

export const TAPPED = { x: 900, y: 398 };
const PEG = { x: 1302, y: 588 };
const PLUCKED = 1062;
const TURNS = ['first', 'second', 'third'];
export const TURN = 0.6;

export const smooth = (p: number) => (p <= 0 ? 0 : p >= 1 ? 1 : p * p * (3 - 2 * p));
const mix = (a: number, b: number, t: number) => a + (b - a) * t;
/** 0 to 1, there on the beat `on`, and back to 0 after `off`. */
const during = (t: number, on: number, off: number, attack = 0.5, release = 0.5) => smooth((t - on + attack) / attack) * (1 - smooth((t - off) / release));
/** Goes from value to value, each time there a little after its beat. */
const through = (t: number, first: number, ...changes: [beat: number, value: number][]) => changes.reduce((value, [beat, next]) => mix(value, next, smooth((t - beat) / 0.35)), first);
const hatPop = (since: number) => (since <= 0 || since >= 1.2 ? 0 : since < 0.75 ? Math.sin((since / 0.75) * Math.PI) : 0.14 * Math.sin(((since - 0.75) / 0.45) * Math.PI));
const landing = (since: number) => (since <= 0 ? 0 : 0.13 * Math.exp(-4 * since) * Math.cos(since * 9));

/** How high the top string is at `x`, with the cat on it at `cat`. */
type StringUnder = (cat: number) => (x: number) => number;

const REST: Omit<Pose, 'x'> = {
  lift: 0, crouch: 4, sit: 0, shift: 0, lean: 0, squash: 0, look: 1, tilt: 0, hat: 0,
  handLx: -66, handLy: -112, handRx: 66, handRy: -112,
  footLx: -28, footLy: 0, toeL: 0, footRx: 28, footRy: 0, toeR: 0,
  banjo: 0, tail: -1, wag: 0, open: 1, face: 'awake',
};

function hold(pose: Pose, strum = 0, along = 150) {
  const { on } = banjoOn(bodyOf(pose), pose.lean);
  [pose.handLx, pose.handLy] = on(-6 - strum * 0.3, -10 + strum);
  [pose.handRx, pose.handRy] = on(along, 5);
  pose.banjo = 1;
}

function strumOf(step: string, beat: number) {
  const stroke = strokesAround(step, 'banjo', beat);
  if (!stroke) return 0;
  const force = stroke.stroke === 'X' ? 1 : 0.55;
  return 20 * force * Math.exp(-5 * stroke.since) - 10 * smooth(1 - stroke.until / 0.2);
}

/** Samba leans on its second beat, with the open stroke of the surdo. */
function groove(pose: Pose, t: number, size: number) {
  pose.crouch += size * (6 + 4 * Math.cos(2 * Math.PI * t) - 5 * Math.cos(Math.PI * t));
  pose.lean += size * 3 * Math.sin(Math.PI * t);
  pose.shift += size * 7 * Math.sin(Math.PI * t);
  pose.tilt += size * (4 * Math.sin(Math.PI * t + 0.9) - 2 * Math.cos(2 * Math.PI * t));
}

type Moment = { seen: Reading; from?: Pose; under: StringUnder };

function wayIn(step: string, t: number, came: number) {
  const { x, how, from, until, via } = WAYS[step];
  const first = Math.min(1, Math.max(0, t / 0.9));
  const start = via === undefined ? came : mix(came, via, smooth(first));
  const p = Math.min(1, Math.max(0, (t - from) / (until - from)));
  if (how === 'hop') {
    const height = 46 + 0.35 * Math.abs(x - start);
    return { x: mix(start, x, p), lift: 4 * p * (1 - p) * height, crouch: 26 * during(t, from, from, 0.5, 0.15), squash: landing(t - until), air: p > 0 && p < 1 ? Math.sin(p * Math.PI) : 0, step: via === undefined ? 0 : first };
  }
  return { x: mix(start, x, smooth(p)), lift: 0, crouch: 0, squash: 0, air: 0, step: p };
}

const ACTS: Record<string, (pose: Pose, moment: Moment) => void> = {
  cover(pose, { seen }) {
    const t = seen.total();
    const played = ['low', 'mid', 'high', 'top'];
    pose.look = through(t, 1, [5.2, -1], [8.6, 1]);
    pose.face = t > 5.1 && t < 9 ? 'awake' : 'shut';
    pose.tilt = 3 * Math.sin((Math.PI * t) / 4);
    pose.crouch += played.reduce((sum, cue) => sum + 7 * seen.pulse(cue, 1.2), 0);
    groove(pose, t, smooth((t - 6) / 2));
    const picked = played.reduce((sum, cue) => sum + 20 * seen.pulse(cue, 1.4), 0);
    hold(pose, t < 6 ? picked : strumOf('cover', seen.beat()), 144 + 9 * Math.sin((Math.PI * t) / 2));
  },
  sour(pose, { seen }) {
    const t = seen.total();
    const fell = seen.since('sour');
    const again = seen.since('worse');
    const shaken = fell < 0 ? 0 : 15 * Math.exp(-0.9 * fell) * Math.sin(5.5 * fell) + (again < 0 ? 0 : 9 * Math.exp(-1.1 * again) * Math.sin(6 * again));
    pose.look = through(t, 1, [3.9, -1], [5.4, 1]);
    pose.face = fell > -0.05 && t < 4.1 ? 'wince' : t > 5.45 && t < 6.6 ? 'wince' : 'awake';
    pose.lean = shaken + (fell < 0 ? 0 : 2.5 * Math.sin((Math.PI * t) / 2));
    pose.tilt = -shaken * 0.8 + 3 * Math.sin((Math.PI * t) / 4);
    pose.crouch += 18 * during(t, 3.15, 3.6, 0.15, 0.8) + 14 * during(t, 5.7, 6, 0.2, 0.8);
    pose.footRy = 44 * during(t, 3.45, 3.7, 0.4, 0.4);
    pose.footRx += pose.footRy * 0.7;
    pose.toeR = pose.footRy * 0.5;
    pose.hat = hatPop(seen.since('hat'));
    hold(pose, 20 * (seen.pulse('strum', 1.2) + seen.pulse('again', 1.2) + 0.7 * seen.pulse('worse', 1.4)));
    const out = during(t, 3.3, 3.9, 0.28, 0.7);
    const waves = 34 * Math.sin(9 * fell);
    pose.handLx = mix(pose.handLx, -142, out);
    pose.handLy = mix(pose.handLy, -214 + waves, out);
    pose.handRx = mix(pose.handRx, 142, out);
    pose.handRy = mix(pose.handRy, -214 - waves, out);
  },
  pile(pose, { seen }) {
    const t = seen.total();
    const flinch = ['account', 'trial', 'update'].reduce((sum, cue) => sum + seen.pulse(cue, 1.6), 0);
    const covered = during(t, 3.4, 99, 0.4);
    pose.look = through(t, 1, [0.75, -1]);
    pose.tail = 1;
    pose.face = seen.since('trial') > 0 ? 'wince' : 'awake';
    pose.lean = -7 * during(t, 1.5, 2.2, 0.5, 0.3) + 5 * smooth((t - 2.2) / 0.4) + 5 * flinch;
    pose.crouch += 13 * covered + 10 * flinch + 26 * seen.pulse('groan', 1.6);
    pose.tilt = 5 * covered * Math.sin(Math.PI * t) + 4 * flinch;
    pose.hat = hatPop(seen.since('groan'));
    pose.handLx = mix(-66, -86, covered);
    pose.handLy = mix(-112, -318 + pose.crouch, covered);
    pose.handRx = mix(66, 92, covered) + pose.lean;
    pose.handRy = mix(-112, -314 + pose.crouch, covered);
  },
  hush(pose, { seen, under }) {
    const t = seen.total();
    const closer = during(t, 1.7, 3.5, 1.2, 1.1);
    const stretched = during(t, 2.75, 3.25, 0.8, 0.8);
    pose.x -= CLOSER * closer;
    walk(pose, closer * CLOSER, closer > 0.02 && closer < 0.98);
    pose.look = -1;
    pose.tail = 1;
    pose.face = t > 4.2 ? 'shut' : 'awake';
    pose.lean = -25 * stretched;
    pose.shift = -10 * stretched;
    pose.crouch += 22 * during(t, 0.5, 0.6, 0.5, 0.8) - 6 * stretched + 3 * Math.sin((Math.PI * t) / 4);
    pose.tilt = 10 * stretched + 8 * smooth((t - 3.8) / 0.8) + 3 * Math.sin((Math.PI * t) / 4);
    listen(pose, smooth((t - 4.1) / 0.8));
    const press = during(t, 3, 3.12, 0.3, 0.3);
    const raised = during(t, 2.75, 3.3, 0.8, 0.8);
    const ground = under(pose.x)(pose.x);
    pose.handLx = mix(pose.handLx, TAPPED.x + 10 + 26 * (1 - press) - pose.x, raised);
    pose.handLy = mix(pose.handLy, TAPPED.y + 8 + 24 * (1 - press) - ground, raised);
  },
  match(pose, { seen, under }) {
    const t = seen.total();
    const one = seen.since('one');
    const down = during(t, 0.95, 1.02, 0.7, 0.8);
    const gripped = during(t, 3.4, 11.35, 1.2, 0.5);
    const wrist = TURNS.reduce((sum, cue) => {
      const since = seen.since(cue);
      return sum + (since < 0 ? 0 : smooth(since / TURN) - smooth((since - TURN - 0.15) / 0.5));
    }, 0);
    const joy = one > 0 && one < 0.75 ? Math.sin((one / 0.75) * Math.PI) : 0;
    const cheer = during(t, 11.35, 12.6, 0.35, 0.9);
    const up = under(pose.x);
    pose.look = -1;
    pose.tail = -1;
    pose.face = one > 0 && one < 2.4 ? 'laugh' : t < 1.9 || (t > 5.2 && t < 6.7) ? 'awake' : 'shut';
    pose.lean = -13 * down + gripped * (5 + 5 * wrist) + (one > 2.4 ? 2 * Math.sin((Math.PI * t) / 2) : 0);
    pose.crouch += 46 * down + 3 * Math.sin((Math.PI * t) / 4) + 16 * during(t, 11, 11, 0.4, 0.1);
    pose.tilt = 6 + 5 * gripped * wrist + 3 * Math.sin((Math.PI * t) / 4) - 8 * cheer;
    pose.lift += 46 * joy;
    pose.squash += landing(one - 0.75);
    if (one > 2) groove(pose, t, 0.5 * smooth((one - 2) / 2));
    listen(pose, smooth((t - 1.6) / 0.8) * (1 - cheer));
    const ground = up(pose.x) - pose.lift;
    pose.handLx = mix(pose.handLx, PLUCKED - pose.x, down);
    pose.handLy = mix(pose.handLy, up(PLUCKED) - 12 - ground, down);
    const angle = ((158 + 62 * wrist) * Math.PI) / 180;
    pose.handRx = mix(pose.handRx, PEG.x + 25 * Math.cos(angle) - pose.x, gripped);
    pose.handRy = mix(pose.handRy, PEG.y + 25 * Math.sin(angle) - ground, gripped);
    pose.handLx = mix(pose.handLx, -112, cheer);
    pose.handLy = mix(pose.handLy, -330, cheer);
    pose.handRx = mix(pose.handRx, 112, cheer);
    pose.handRy = mix(pose.handRy, -330, cheer);
  },
  play(pose, { seen }) {
    const t = seen.total();
    const danced = smooth(seen.since('leap') / 0.8);
    const notes = ['d', 'g', 'b', 'high'].reduce((sum, cue) => sum + seen.pulse(cue, 1.2), 0);
    pose.look = through(t, -1, [4.2, 1]);
    pose.face = t > 4.9 ? 'laugh' : 'awake';
    pose.tilt = 9 * notes * (pose.look < 0 ? -1 : 1);
    pose.crouch += 6 * notes + 30 * during(t, 4.7, 4.75, 0.7, 0.15);
    groove(pose, t, danced);
    const kick = danced * Math.max(0, Math.sin((Math.PI * (t - 0.5)) / 2)) ** 1.5;
    const other = danced * Math.max(0, -Math.sin((Math.PI * (t - 0.5)) / 2)) ** 1.5;
    pose.footRx += 74 * kick; pose.footRy = 62 * kick; pose.toeR = 40 * kick;
    pose.footLx -= 60 * other; pose.footLy = 48 * other; pose.toeL = 40 * other;
    pose.shift += 8 * (other - kick);
    hold(pose, t < 5.5 ? 16 * notes : strumOf('play', seen.beat()), 142 + 11 * Math.sin((Math.PI * t) / 2));
    if (pose.lift > 0) pose.footRy = Math.max(pose.footRy, pose.lift * 0.3);
  },
  rest(pose, { seen }) {
    const t = seen.total();
    const answered = seen.since('d') < 0 ? 0 : ['d', 'g', 'b', 'high'].reduce((sum, cue) => sum + Math.exp(-4 * seen.sinceLast(cue)), 0);
    pose.sit = 1;
    pose.look = -1;
    pose.face = 'shut';
    pose.tilt = 7 + 3 * Math.sin((Math.PI * t) / 4);
    pose.lean = 1.5 * Math.sin((Math.PI * t) / 4);
    pose.crouch = 0;
    pose.footLx = -34 + 5 * Math.sin((Math.PI * t) / 2);
    pose.footRx = 34 + 5 * Math.sin((Math.PI * t) / 2 + 1);
    pose.footLy = -72; pose.footRy = -72;
    hold(pose, 14 * answered);
  },
};

function listen(pose: Pose, much: number) {
  const { neck } = bodyOf(pose);
  pose.handLx = mix(pose.handLx, neck[0] - 86, much);
  pose.handLy = mix(pose.handLy, neck[1] - 72, much);
}

function walk(pose: Pose, gone: number, moving: boolean) {
  if (!moving) return;
  const swing = Math.sin((gone / STRIDE) * Math.PI);
  pose.footLy = 20 * Math.max(0, swing);
  pose.footRy = 20 * Math.max(0, -swing);
}

const BLINK = { every: 7.3, lasts: 0.26 };

/** What the cat does on this moment of a step, wherever it came from. */
export function poseAt(step: string, moment: Moment): Pose {
  const { seen, from } = moment;
  const t = seen.total();
  const start = from?.x ?? WAYS[step].x;
  const way = wayIn(step, t, start);
  const pose: Pose = { ...REST, x: way.x, lift: way.lift, squash: way.squash, crouch: REST.crouch + way.crouch + 2 * Math.sin((Math.PI * t) / 2), wag: (Math.PI * t) / 2 };
  ACTS[step](pose, moment);
  pose.open *= Math.min(1, Math.abs((((t % BLINK.every) + BLINK.every) % BLINK.every) / BLINK.lasts - 1) + (t < 0.6 ? 1 : 0));
  if (way.air) pose.toeL = pose.toeR = 24 * way.air;
  if (!from) return pose;

  const come = smooth(t / (BLEND[step] ?? 0.8));
  const blended = { ...pose };
  for (const [name, value] of Object.entries(pose) as [keyof Pose, number | string][]) {
    if (typeof value === 'number' && !['x', 'wag', 'look', 'lift', 'squash'].includes(name)) Object.assign(blended, { [name]: mix(from[name] as number, value, come) });
  }
  blended.lift = Math.max(pose.lift, from.lift * (1 - smooth(t / 0.25)));
  if (come < 0.3) blended.face = from.face;

  const { x, how, via } = WAYS[step];
  const travel = (via ?? x) - start;
  const ahead = (how === 'walk' || via !== undefined) && Math.abs(travel) > 50 ? Math.sign(travel) : pose.look;
  blended.look = mix(mix(from.look, ahead, smooth(t / 0.3)), pose.look, smooth((t - 0.7) / 0.3));
  if (way.step > 0 && way.step < 1 && Math.abs(travel) > 12) {
    walk(blended, Math.abs(way.x - start), true);
    blended.lean += 5 * Math.sign(travel) * Math.sin(way.step * Math.PI);
  }
  return blended;
}

/** Contacts that have a sound: the beat each really happens on, found by looking and not by what was meant. */
export function contactsOf(step: string, read: (beat: number) => Reading, under: StringUnder) {
  const { how, x } = WAYS[step];
  const scan = (cue: number, far: (pose: Pose) => number) => {
    const beats = Array.from({ length: 161 }, (_, i) => cue - 0.4 + i * 0.005);
    const all = beats.map((beat) => far(poseAt(step, { seen: read(beat), from: { ...REST, x: x + 30 }, under })));
    return beats[all.indexOf(Math.min(...all))];
  };
  const found: { cue: string; beat: number }[] = [];
  const now = read(0);
  const cueAt = (cue: string) => -now.since(cue);
  if (how === 'hop') {
    const cue = step === 'sour' ? 'strum' : 'leap';
    const at = cueAt(cue);
    const airborne = Array.from({ length: 400 }, (_, i) => at + 0.5 - i * 0.005).find((beat) => poseAt(step, { seen: read(beat), from: { ...REST, x: x + 30 }, under }).lift > 0.5)!;
    found.push({ cue, beat: airborne });
  }
  if (step === 'hush') found.push({ cue: 'tap', beat: scan(cueAt('tap'), (pose) => Math.hypot(pose.x + pose.handLx - TAPPED.x - 10, under(pose.x)(pose.x) + pose.handLy - TAPPED.y - 8)) });
  if (step === 'match') found.push({ cue: 'pluck', beat: scan(cueAt('pluck'), (pose) => Math.abs(under(pose.x)(pose.x) + pose.handLy - under(pose.x)(PLUCKED) + 12)) });
  return found;
}

/** The cat from frame to frame: remembers where it was when a step began, so whatever comes next starts from there. */
export function createCat() {
  let from: Pose | undefined;
  let shown: Pose | undefined;
  return {
    enter: (jump: boolean) => void (from = jump ? undefined : shown),
    pose: (step: string, seen: Reading, under: StringUnder) => (shown = poseAt(step, { seen, from, under })),
  };
}
