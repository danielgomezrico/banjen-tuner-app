import { bow, tube, type Point } from './ink';

/** The cat in one moment. Lengths are in units of the scene, counted from the foot point on the string, y down. Angles in degrees. */
export type Pose = {
  x: number;
  lift: number;
  crouch: number;
  /** 0 stands, 1 sits on the string with the legs over it. */
  sit: number;
  /** Where the hips go while the feet stay. */
  shift: number;
  lean: number;
  squash: number;
  /** The way the head looks: -1 left, 1 right. The body is seen from the front and never turns. */
  look: number;
  tilt: number;
  hat: number;
  handLx: number; handLy: number;
  handRx: number; handRy: number;
  footLx: number; footLy: number; toeL: number;
  footRx: number; footRy: number; toeR: number;
  /** 1 in front of the body, 0 slung over the back. */
  banjo: number;
  /** -1 has the tail on the left, 1 on the right. */
  tail: number;
  wag: number;
  /** Eyelids of the awake face. */
  open: number;
  face: Face;
};
export const FACES = ['awake', 'shut', 'wince', 'laugh'] as const;
export type Face = (typeof FACES)[number];

const [UPPER, FORE] = [104, 108];
const [THIGH, SHIN] = [58, 56];
const [HIPS, SEAT, BACK, NECK] = [116, 34, 92, 136];
const LINE = 5;
/** Ink lies a little to the lower right of the paper, so every line is thin on one side and thick on the other. */
const DROP: Point = [1.6, 2];

const mix = (a: number, b: number, t: number) => a + (b - a) * t;
const add = (a: Point, b: Point): Point => [a[0] + b[0], a[1] + b[1]];
const clamp = (n: number, low: number, high: number) => Math.min(high, Math.max(low, n));
function turned([x, y]: Point, degrees: number): Point {
  const [sin, cos] = [Math.sin((degrees * Math.PI) / 180), Math.cos((degrees * Math.PI) / 180)];
  return [x * cos - y * sin, x * sin + y * cos];
}

/** Where a joint goes so both bones reach `to`, and where the end really is when that is too far. `side` says which way it
 *  bends; between -1 and 1 the limb points at the viewer, so it can change sides without a jump. */
function reach(from: Point, to: Point, upper: number, lower: number, side: number) {
  const [dx, dy] = [to[0] - from[0], to[1] - from[1]];
  const wanted = Math.max(1, Math.hypot(dx, dy));
  const far = clamp(wanted, Math.abs(upper - lower) + 1, upper + lower - 1);
  const [ux, uy] = [dx / wanted, dy / wanted];
  const along = (upper * upper - lower * lower + far * far) / (2 * far);
  const out = Math.sqrt(Math.max(0, upper * upper - along * along)) * side;
  const end: Point = [from[0] + ux * Math.min(wanted, far), from[1] + uy * Math.min(wanted, far)];
  return { joint: [from[0] + ux * along - uy * out, from[1] + uy * along + ux * out] as Point, end };
}

/** Hips, shoulders and neck: what the hands are aimed from, before anything is drawn. */
export function bodyOf({ crouch, sit, shift, lean }: Pick<Pose, 'crouch' | 'sit' | 'shift' | 'lean'>) {
  const hip: Point = [shift, -mix(HIPS - crouch, SEAT, sit)];
  const up = (far: number, side = 0) => add(hip, turned([side, -far], lean));
  return { hip, up, neck: up(NECK), shoulders: [up(BACK - 2, -37), up(BACK - 2, 37)] as const };
}
type Body = ReturnType<typeof bodyOf>;

/** The banjo in front: the middle of its drum, and where the hands go on it. */
const TILT = 42;
export function banjoOn(body: Body, lean: number) {
  const drum = body.up(34, -14);
  const on = (along: number, side = 0) => add(drum, turned([side, -along], TILT + lean * 0.6));
  return { drum, turn: TILT + lean * 0.6, on };
}
const BEHIND = { along: 52, side: -6, turn: 34 };

/** The neck, in the traced head. */
const PIVOT: Point = [-30, -212];
type Attributes = Record<string, string>;
const n = (value: number) => value.toFixed(1);
const move = ([x, y]: Point, turn = 0, sx = 1, sy = sx) => `translate(${n(x)} ${n(y)}) rotate(${n(turn)}) scale(${sx.toFixed(3)} ${sy.toFixed(3)})`;
const grown = (halves: number[]) => halves.map((half) => half + LINE);
const dropped = (spine: Point[]) => spine.map((point) => add(point, DROP));
const strokes = (lines: Point[][]) => lines.map((line) => `M${line.map(([x, y]) => `${n(x)} ${n(y)}`).join('L')}`).join('');

function armOf(shoulder: Point, hand: Point, side: -1 | 1, chest: Point) {
  const wanted = Math.max(1, Math.hypot(hand[0] - shoulder[0], hand[1] - shoulder[1]));
  const down = ((hand[1] - shoulder[1]) * 0.94 - (hand[0] - shoulder[0]) * 0.35 * side) / wanted;
  const { joint, end } = reach(shoulder, hand, UPPER, FORE, -side * clamp(down * 2.6, -1, 1));
  const long = Math.max(1, Math.hypot(end[0] - joint[0], end[1] - joint[1]));
  const way: Point = [(end[0] - joint[0]) / long, (end[1] - joint[1]) / long];
  const back = (far: number, across = 0): Point => [end[0] - way[0] * far - way[1] * across, end[1] - way[1] * far + way[0] * across];
  const spine = [...bow(shoulder, joint, back(26), 6), back(8), back(-4)];
  const halves = [20, 19, 18, 17, 16, 15, 21, 20];
  const inside: Point = [mix(shoulder[0], chest[0], 0.45), mix(shoulder[1], chest[1], 0.45)];
  return {
    end,
    ink: tube(dropped(spine), grown(halves)),
    paper: tube([inside, ...spine], [17, ...halves]),
    lines: strokes([[back(-22, -7), back(-9, -8)], [back(-22, 6), back(-9, 7)], [back(52, 9), back(62, 10)], [back(66, 7), back(78, 8)]]),
  };
}

function legOf(hip: Point, foot: Point, side: -1 | 1, toe: number) {
  const { joint, end } = reach(hip, add(foot, turned([0, -14], toe * side)), THIGH, SHIN, -side);
  const on = (far: number, up = 0) => add(end, turned([far * side, -up], toe * side));
  const sole = [on(-9, 1), on(8, 2), on(24, 0)];
  return {
    ink: tube(dropped(bow(hip, joint, end, 6)), grown([27, 26, 23, 19, 16, 14])) + tube(dropped(sole), grown([13, 15, 13])),
    paper: tube(bow(hip, joint, end, 6), [27, 26, 23, 19, 16, 14]) + tube(sole, [13, 15, 13]),
    lines: strokes([[on(37, 3), on(26, 4)], [on(34, -8), on(24, -6)]]),
  };
}

function tailOf(root: Point, side: number, wag: number) {
  const spine = Array.from({ length: 8 }, (_, i): Point => {
    const t = i / 7;
    const swing = Math.sin(wag - t * 2.4) * 16 * t;
    return [root[0] + side * (18 + 118 * Math.sin(t * 1.9)) - side * 34 * t * t + swing, root[1] + 34 * Math.sin(t * 3.1) - 128 * t * t + swing * 0.3];
  });
  const halves = [16, 16, 16, 16, 16, 17, 18, 16];
  return { ink: tube(dropped(spine), grown(halves)), paper: tube(spine, halves) };
}

/** Every number the drawing needs for a pose, by part. `rise(x)` is how much higher than under the cat the string is at `x`. */
export function shapesOf(pose: Pose, rise: (x: number) => number = () => 0): Record<string, Attributes> {
  const body = bodyOf(pose);
  const { hip, up, neck, shoulders } = body;
  const chest = up(BACK);
  const spine = [up(29), up(44), up(60), up(78), up(102), up(126)];
  const halves = [46, 52, 52, 48, 44, 27];
  const ground = (x: number, high: number) => -high - rise(x) * clamp(1 - (pose.lift + Math.abs(high)) / 40, 0, 1) * (1 - pose.sit);
  const left = legOf(add(hip, [-23, 2]), [pose.footLx, ground(pose.footLx, pose.footLy)], -1, pose.toeL);
  const right = legOf(add(hip, [23, 2]), [pose.footRx, ground(pose.footRx, pose.footRy)], 1, pose.toeR);
  const armL = armOf(shoulders[0], [pose.handLx, pose.handLy], -1, chest);
  const armR = armOf(shoulders[1], [pose.handRx, pose.handRy], 1, chest);
  const tail = tailOf(add(hip, [pose.tail * 26, 12]), pose.tail, pose.wag);

  const held = banjoOn(body, pose.lean);
  const slung = { at: up(BEHIND.along, BEHIND.side), turn: BEHIND.turn + pose.lean };
  // It goes round the body: thin as it passes the side, and there it changes from behind to in front.
  const round = Math.max(0.3, Math.abs(1 - 2 * pose.banjo));
  const swing = 74 * Math.sin(Math.PI * clamp(pose.banjo, 0, 1));
  const place = (at: Point, turn: number) => move([at[0] - swing, at[1]], turn, round, 1);
  const isFront = pose.banjo > 0.5;

  // A head seen from the front would need its own drawing: it turns as paper does, and is never thinner than this.
  const look = (pose.look < 0 ? -1 : 1) * Math.max(0.45, Math.abs(pose.look));
  const shown = (when: boolean) => ({ display: when ? 'inline' : 'none' });
  return {
    root: { transform: `scale(${(1 + pose.squash).toFixed(3)} ${(1 - pose.squash).toFixed(3)})` },
    tailInk: { d: tail.ink },
    tailPaper: { d: tail.paper },
    slung: { transform: place(slung.at, slung.turn), ...shown(!isFront) },
    bodyInk: { d: tube(dropped(spine), grown(halves)) + left.ink + right.ink + armL.ink + armR.ink },
    bodyPaper: { d: tube(spine, halves) + left.paper + right.paper },
    bodyLines: { d: left.lines + right.lines + strokes([[up(84, -6), up(76, -8)], [up(80, 8), up(70, 7)], [up(30, 44), up(18, 47)], [up(20, 38), up(8, 41)], [up(26, -46), up(14, -48)]]) },
    tie: { transform: move(up(NECK - 27), pose.lean + pose.tilt * 0.4) },
    held: { transform: place(held.drum, held.turn), ...shown(isFront) },
    head: { transform: `${move(neck, pose.tilt, look, 1)} translate(${-PIVOT[0]} ${-PIVOT[1]})` },
    hat: { transform: `translate(${n(4 * pose.hat)} ${n(-46 * pose.hat)}) rotate(${n(-19 * pose.hat)} -30 -345)` },
    eyes: { transform: `translate(0 -290) scale(1 ${clamp(pose.open, 0.08, 1).toFixed(2)}) translate(0 290)` },
    ...Object.fromEntries(FACES.map((face) => [face, shown(face === pose.face)])),
    armLInk: { d: armL.ink }, armLPaper: { d: armL.paper }, armLLines: { d: armL.lines },
    armRInk: { d: armR.ink }, armRPaper: { d: armR.paper }, armRLines: { d: armR.lines },
    handL: { transform: move(armL.end) },
    handR: { transform: move(armR.end) },
  };
}

/** Puts a drawn cat into a pose. */
export function moveCat(cat: Element) {
  const parts = new Map([...cat.querySelectorAll('[data-part]')].map((el) => [el.getAttribute('data-part')!, el]));
  const last = new Map<string, string>();
  return (pose: Pose, rise: (x: number) => number) => {
    for (const [part, attributes] of Object.entries(shapesOf(pose, rise))) {
      for (const [name, value] of Object.entries(attributes)) {
        const key = `${part} ${name}`;
        if (last.get(key) === value) continue;
        last.set(key, value);
        parts.get(part)!.setAttribute(name, value);
      }
    }
  };
}
