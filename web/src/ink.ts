export const INK = '#3a1c12';
export const PAPER = '#fff8ea';

export type Point = readonly [x: number, y: number];

const at = (points: readonly number[]) => points.map((n) => n.toFixed(1)).join(' ');

/** One closed line through all the points, without corners. */
export function ring(points: Point[]) {
  const get = (i: number) => points[(i + points.length) % points.length];
  const curve = points.map((start, i) => {
    const [before, end, next] = [get(i - 1), get(i + 1), get(i + 2)];
    return `C${at([start[0] + (end[0] - before[0]) / 6, start[1] + (end[1] - before[1]) / 6, end[0] - (next[0] - start[0]) / 6, end[1] - (next[1] - start[1]) / 6, ...end])}`;
  });
  return `M${at(points[0])}${curve.join('')}Z`;
}

/** A line drawn by a hand: never two the same, never quite round. */
export function blob(cx: number, cy: number, rx: number, ry: number, seed: number, uneven = 0.012, points = 14) {
  return ring(Array.from({ length: points }, (_, i) => {
    const angle = (i / points) * Math.PI * 2;
    const far = 1 + uneven * (Math.sin(angle * 2 + seed) + Math.sin(angle * 5 + seed * 3.1));
    return [cx + Math.cos(angle) * rx * far, cy + Math.sin(angle) * ry * far];
  }));
}

export const pen = (d: string, wide = 6, extra = '') => `<path d="${d}" fill="none" stroke="${INK}" stroke-width="${wide}" stroke-linecap="round" stroke-linejoin="round" ${extra}/>`;

/** A spine with a width at each of its points, closed with a round end on both sides: every limb, the tail and the body. */
export function tube(spine: Point[], halves: number[]) {
  const last = spine.length - 1;
  const normal = (i: number): Point => {
    const [a, b] = [spine[Math.max(0, i - 1)], spine[Math.min(last, i + 1)]];
    const long = Math.hypot(b[0] - a[0], b[1] - a[1]) || 1;
    return [-(b[1] - a[1]) / long, (b[0] - a[0]) / long];
  };
  const side = (i: number, way: number): Point => {
    const [nx, ny] = normal(i);
    return [spine[i][0] + nx * halves[i] * way, spine[i][1] + ny * halves[i] * way];
  };
  const cap = (i: number, way: number): Point => {
    const [nx, ny] = normal(i);
    return [spine[i][0] + ny * halves[i] * way, spine[i][1] - nx * halves[i] * way];
  };
  return ring([...spine.map((_, i) => side(i, 1)), cap(last, 1), ...spine.map((_, i) => side(last - i, -1)), cap(0, -1)]);
}

/** The points of a bow from `a` to `b` that passes `middle` halfway. */
export function bow(a: Point, middle: Point, b: Point, count = 7): Point[] {
  const pull = [2 * middle[0] - (a[0] + b[0]) / 2, 2 * middle[1] - (a[1] + b[1]) / 2];
  return Array.from({ length: count }, (_, i) => {
    const t = i / (count - 1);
    const mix = (axis: 0 | 1) => (1 - t) ** 2 * a[axis] + 2 * t * (1 - t) * pull[axis] + t * t * b[axis];
    return [mix(0), mix(1)];
  });
}
