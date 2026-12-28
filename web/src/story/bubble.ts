export type BubbleCut = {
  /** Size of the body, without the tail. */
  wide: number;
  high: number;
  /** Where the body lies seen from the tip, in degrees: 0 above it, 90 to its right. */
  way: number;
  /** From the tip to the edge of the body. */
  reach: number;
  /** 2 is an oval, 4 a worn block, 8 nearly a box. */
  square?: number;
  /** How far the hand was from a perfect line, as a share of `high`. */
  wobble?: number;
  /** Width of the tail where it leaves the body. */
  root?: number;
  /** How much the tail curls, as a share of `reach`. */
  curl?: number;
  seed?: number;
};

const POINTS = 22;

/** Distance from the middle to the edge of a body, in the direction (x, y). */
export function edgeOf(wide: number, high: number, x: number, y: number, square = 4) {
  return (Math.abs((2 * x) / wide) ** square + Math.abs((2 * y) / high) ** square) ** (-1 / square);
}

/** The middle of the body seen from the tip, with y down. */
export function middleOf({ wide, high, way, reach, square }: BubbleCut) {
  const angle = (way * Math.PI) / 180;
  const [x, y] = [Math.sin(angle), -Math.cos(angle)];
  const far = reach + edgeOf(wide, high, x, y, square);
  return { x: x * far, y: y * far };
}

/** The outline of a bubble as an SVG path. The tip of its tail is at 0,0: put that on what speaks, and grow it from there. */
export function cutBubble(cut: BubbleCut) {
  const { wide, high, reach, square = 4, wobble = 0.03, root = high * 0.42, curl = 0.3, seed = 0 } = cut;
  const middle = middleOf(cut);
  const toTip = Math.atan2(-middle.y, -middle.x);
  const edge = (angle: number) => {
    const uneven = Math.sin(angle * 2 + seed * 2.1) + 0.6 * Math.sin(angle * 3 + seed * 4.7);
    const far = edgeOf(wide, high, Math.cos(angle), Math.sin(angle), square) + uneven * wobble * high;
    return [middle.x + Math.cos(angle) * far, middle.y + Math.sin(angle) * far];
  };
  const half = Math.atan2(root / 2, edgeOf(wide, high, Math.cos(toTip), Math.sin(toTip), square));
  // Points as far apart on the long sides as on the round ends.
  const round = (angle: number) => Math.atan2(Math.sin(angle) * wide, Math.cos(angle) * high);
  const [from, to] = [round(toTip + half), round(toTip - half)];
  const turn = (to - from + Math.PI * 4) % (Math.PI * 2);
  const points = Array.from({ length: POINTS }, (_, i) => {
    const angle = from + (turn * i) / (POINTS - 1);
    return edge(Math.atan2(Math.sin(angle) * high, Math.cos(angle) * wide));
  });
  const at = (i: number) => points[Math.min(POINTS - 1, Math.max(0, i))];
  const say = (...numbers: number[]) => numbers.map((n) => n.toFixed(1)).join(' ');
  const body = points.slice(1).map(([x, y], i) => {
    const [before, start, next] = [at(i - 1), at(i), at(i + 2)];
    return `C${say(start[0] + (x - before[0]) / 6, start[1] + (y - before[1]) / 6, x - (next[0] - start[0]) / 6, y - (next[1] - start[1]) / 6, x, y)}`;
  });
  const [first, last] = [points[0], points[POINTS - 1]];
  const side = { x: -Math.sin(toTip) * reach * curl, y: Math.cos(toTip) * reach * curl };
  const bend = ([x, y]: number[]) => say(x * 0.42 + side.x, y * 0.42 + side.y);
  return { path: `M${say(...first)}${body.join('')}Q${bend(last)} 0 0Q${bend(first)} ${say(...first)}Z`, ...middle };
}
