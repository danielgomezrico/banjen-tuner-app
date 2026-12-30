import { cutBubble } from './story/bubble';
import { CAST, PLACES } from './cast';
import { COVER_AT, PLAYS_AT, TAPPED as SCREEN, poseAt } from './cat-motion';
import { drawCat } from './cat-drawing';
import type { Copy } from './copy';
import { INK, PAPER, blob, pen } from './ink';
import score from './score.json';
import { createClock } from './story/clock';
import { readScore } from './story/score';
import { NUT, STRINGS, straight } from './wire';

/** What the phone sends to the ears of the cat. banjo.ts moves it. */
const WAVES = 4;

const [ORANGE, AMBER, BLUE, RUST] = STRINGS.map(({ color }) => color);

/** A strip of paper cut with scissors along a horizon: straight snips, a pale edge, a shadow on the sheet behind. */
function hill(name: string, points: number[][], parallax: number) {
  const line = `M-1000 1500L${points.map(([x, y]) => `${x} ${y}`).join('L')}L2700 1500Z`;
  return `<g class="hill" style="--n:${parallax}"><path d="${line}" transform="translate(-6 -9)" fill="${INK}" opacity=".13"/><path d="${line}" class="${name}-edge"/><path d="${line}" class="${name}" transform="translate(2 7)"/></g>`;
}

/** As it stands before any script runs. banjo.ts moves it from there. */
const first = createClock(readScore(score as never)).seenThrough(() => 1);
const cat = `<g data-actor="cat" transform="translate(${COVER_AT} ${straight(0, COVER_AT).toFixed(1)})"><g data-touch="4">${drawCat(poseAt('cover', { seen: first, under: () => (x) => straight(0, x) }))}</g></g>`;

/** The second of two notes, behind the first until they are one. The title of `match` has the same: see scene.css. */
const DOUBLE = '#a8431f';
/** Banjen's own screen: the four strings, their names, nothing else. */
const appScreen = `<g fill="${INK}"><text class="mark" x="2" y="-221">BANJEN</text>${['D4', 'B3', 'G3', 'D3']
  .map((name, i) => {
    const x = 39 - i * 26;
    return `<path class="screen-line" d="M${x} -200V-74" stroke="${STRINGS[i].color}" stroke-width="4" stroke-linecap="round"/><path d="M${x} -36V-20" stroke="${STRINGS[i].color}" stroke-width="4" stroke-linecap="round" opacity=".55"/><text class="string-name" x="${x}" y="-48">${name}</text>`;
  })
  .join('')}</g>`;
const ticks = Array.from({ length: 9 }, (_, i) => `<path d="M0 -62V-${i % 4 ? 70 : 76}" transform="rotate(${-64 + i * 16})" stroke="${INK}" stroke-width="4" stroke-linecap="round"/>`).join('');
const CASE = 'M-60 0C-66 -2 -68 -10 -68 -22L-67 -238C-67 -254 -58 -261 -44 -261L45 -260C60 -260 67 -252 67 -238L68 -20C68 -6 62 0 48 0Z';
const phone = `<g data-actor="phone"><g data-ride data-at="${PLACES('phone')}"><g data-touch="5">
<g class="phone-in keep" data-in="pile hush match play rest"><path class="double" d="${CASE}" fill="${DOUBLE}" opacity="0"/><g class="speaks">
<path d="${CASE}" fill="${INK}"/>
<path class="glass" d="M-57 -22L-56 -236C-56 -245 -52 -249 -44 -249L44 -248C53 -248 56 -244 56 -236L57 -20C57 -13 53 -11 46 -11L-46 -11C-54 -11 -57 -14 -57 -22Z"/>
<g class="keep" data-in="pile"><g transform="translate(0 -122) scale(.7)">${ticks}<g class="needle"><path d="M-5 0L0 -72L5 0Z" fill="${ORANGE}" stroke="${INK}" stroke-width="3" stroke-linejoin="round"/></g><circle r="9" fill="${INK}"/></g><g class="flicker" fill="${INK}"><path d="M-40 -86H40V-76H-40Z" opacity=".25"/><path d="M-40 -66H18V-56H-40Z" opacity=".25"/><path d="M-40 -46H30V-36H-40Z" opacity=".25"/></g></g>
<g class="keep" data-in="hush match play rest">${appScreen}</g>
<g class="keep goes-dark" data-in="rest" data-cue="off"><path d="M-57 -22L-56 -236C-56 -245 -52 -249 -44 -249L44 -248C53 -248 56 -244 56 -236L57 -20C57 -13 53 -11 46 -11L-46 -11C-54 -11 -57 -14 -57 -22Z" fill="#241310"/></g>
</g></g></g></g></g>`;

/** The bird's own drum: a hoop and a skin, seen from the side. It goes where the bird goes. */
const tamborim = `<path d="M-70 -25L70 -29L64 0L-63 1Z" fill="${RUST}" stroke="${INK}" stroke-width="6" stroke-linejoin="round"/><path d="M-73 -29L74 -32" stroke="${INK}" stroke-width="13" stroke-linecap="round"/><path d="M-72 -29L73 -32" stroke="${PAPER}" stroke-width="4.500" stroke-linecap="round"/>${[-42, 0, 42].map((x) => `<path d="M${x} -20V-7" stroke="${INK}" stroke-width="5" stroke-linecap="round"/>`).join('')}`;
const bird = `<g data-actor="bird"><g data-ride data-at="${PLACES('bird')}"><g data-touch="6"><g class="keep" data-in="cover sour play rest">${tamborim}<g transform="translate(-6 -28)"><g class="swoop" data-cue="bird" data-late="-1"><g class="pecks"><g class="peck">
<path d="M-34 -44C-40 -30 -30 -12 -8 -10C16 -8 30 -22 30 -40C30 -54 22 -64 10 -64C-2 -64 -8 -56 -10 -48C-20 -50 -28 -56 -44 -62C-46 -54 -42 -48 -34 -44Z" fill="${ORANGE}" transform="translate(3 3)"/>
${pen('M-34 -44C-40 -30 -30 -12 -8 -10C16 -8 30 -22 30 -40C30 -54 22 -64 10 -64C-2 -64 -8 -56 -10 -48C-20 -50 -28 -56 -44 -62C-46 -54 -42 -48 -34 -44Z', 5)}
<path d="M29 -48L44 -43L29 -38Z" fill="${INK}"/><g class="blink" style="--n:4"><circle cx="14" cy="-48" r="4.500" fill="${INK}"/></g>${pen('M-20 -34C-10 -24 4 -26 10 -36M-6 -10L-8 1M6 -10L6 1', 4.5)}
</g></g></g></g></g></g></g></g>`;

const string = ({ wide }: (typeof STRINGS)[number], i: number) => `<g data-string="${i}"><path class="blur" opacity=".3"/>
<path class="line-of wire" fill="none" stroke-width="${wide * 0.72}"/><g class="in-colour" opacity="0"><path class="line-of" fill="none" stroke="${INK}" stroke-width="${wide + 9}"/><path class="line-of" fill="none" stroke="${STRINGS[i].color}" stroke-width="${wide + 1}"/></g><path class="line-of" fill="none" stroke="transparent" stroke-width="46"/></g>`;

const DRUM = { r: 300, hooks: 22 };
const hooks = Array.from({ length: DRUM.hooks }, (_, i) => `<path d="M-8 -${DRUM.r - 6}L-7 -${DRUM.r - 36}L7 -${DRUM.r - 36}L8 -${DRUM.r - 6}Z" transform="rotate(${(i * 360) / DRUM.hooks})" fill="${INK}"/>`).join('');
const rays = Array.from({ length: 16 }, (_, i) => `<path d="M-9 -${DRUM.r + 30}L10 -${DRUM.r + 27}L${i % 2 ? 36 : 48} -${DRUM.r + (i % 2 ? 118 : 172)}L${i % 2 ? -34 : -46} -${DRUM.r + (i % 2 ? 126 : 164)}Z" transform="rotate(${i * 22.5})" fill="${i % 2 ? ORANGE : PAPER}"/>`).join('');
/** The head of the banjo is the sun of this place, and its moon. */
const drum = `<g class="drum"><g class="beaten"><g class="rays keep" data-in="play"><g class="burst-rays" data-cue="leap"><g class="turning">${rays}</g></g></g>
<path d="${blob(8, 14, 318, 318, 2)}" fill="${INK}" opacity=".16"/><path class="rim" d="${blob(0, 0, 312, 311, 1)}" stroke="${INK}" stroke-width="9"/>${hooks}
<path class="skin" d="${blob(0, 0, 262, 262, 4)}" stroke="${INK}" stroke-width="7"/><path d="M-196 -92C-150 -186 -60 -222 30 -214" fill="none" stroke="#fff" stroke-width="16" stroke-linecap="round" opacity=".55"/>
<g class="skin-marks" fill="${INK}" opacity=".1"><path d="${blob(92, 118, 74, 30, 3, 0.07)}"/><path d="${blob(-108, 66, 40, 18, 6, 0.09)}"/><path d="${blob(120, -88, 26, 14, 8, 0.09)}"/></g></g></g>`;

const POSTS = [[1302, 678, 588], [1428, 690, 584], [1428, 866, 996], [1302, 884, 998]] as const;
const head = 'M1236 668C1262 664 1262 634 1302 630C1352 624 1376 650 1424 634C1478 618 1540 634 1560 690C1572 726 1556 750 1578 784C1558 820 1574 846 1556 882C1532 940 1470 944 1424 930C1376 914 1350 948 1302 942C1262 936 1262 912 1236 908Z';
const headstock = `<g class="headstock"><path d="${head}" transform="translate(9 15)" fill="${INK}" opacity=".18"/>
${POSTS.map(([x, , ear], i) => `<path d="M${x} ${ear}V${i < 2 ? 640 : 936}" stroke="${INK}" stroke-width="13"/>`).join('')}
<path class="wood" d="${head}" stroke="${INK}" stroke-width="10" stroke-linejoin="round"/><path class="grain" d="M1262 700C1330 690 1420 716 1548 700M1262 742C1350 726 1430 760 1562 742M1262 826C1340 838 1440 812 1560 832M1262 876C1330 868 1440 892 1540 874" fill="none" stroke="${INK}" stroke-width="3" opacity=".22" stroke-linecap="round"/>
<path d="M1226 664H1248V912H1226Z" fill="${PAPER}" stroke="${INK}" stroke-width="7" stroke-linejoin="round"/>
${POSTS.map(([x, y], i) => `<path d="M1240 ${straight(i, 1240).toFixed(1)}L${x} ${y}" stroke="${INK}" stroke-width="5"/><g transform="translate(${x} ${y})"><circle r="21" fill="${INK}"/><g class="${i ? '' : 'peg-post'}"><circle r="11" fill="${PAPER}"/><path d="M0 -10V10" stroke="${INK}" stroke-width="4"/></g></g>`).join('')}
${POSTS.map(([x, , ear], i) => `<g transform="translate(${x} ${ear})"><g class="${i ? '' : 'peg-ear'}"><path d="${blob(0, 0, 34, 27, i, 0.03, 10)}" fill="${i ? PAPER : ORANGE}" stroke="${INK}" stroke-width="8"/><path d="M-14 -8C-6 -14 4 -14 12 -10" fill="none" stroke="#fff" stroke-width="5" stroke-linecap="round" opacity=".7"/></g></g>`).join('')}</g>`;

const NOTE = 'M10 -8C10 4 0 12 -12 12C-24 12 -30 4 -28 -5C-26 -15 -14 -21 -2 -18L-2 -78L36 -90C40 -76 36 -64 26 -58C30 -68 26 -74 10 -68Z';
const note = (x: number, y: number, color: string, turn = 0, size = 1) =>
  `<g transform="translate(${x} ${y}) rotate(${turn}) scale(${size})"><path d="${NOTE}" transform="translate(4 4)" fill="${color}"/><path d="${NOTE}" fill="none" stroke="${INK}" stroke-width="6" stroke-linejoin="round"/></g>`;
const COVER_NOTES = [['low', 1272, 520, RUST, -8], ['mid', 1330, 448, BLUE, 10], ['high', 1266, 382, AMBER, -4], ['top', 1328, 306, ORANGE, 12], ['more', 872, 452, AMBER, -10], ['more', 838, 342, ORANGE, 12]] as const;
const coverNotes = COVER_NOTES.map(([cue, x, y, color, turn], i) => `<g class="pop" data-cue="${cue}"><g class="bob" style="--n:${i * 1.9}">${note(x, y, color, turn)}</g></g>`).join('');

/** Where each slip hangs from the phone: the tip of its tail, which way it lies, how far. */
const SLIPS = [
  ['account', 846, 482, 8, 166, PAPER],
  ['trial', 906, 494, 41, 284, '#bfe3f2'],
  ['update', 862, 730, 176, 50, '#ffd9a8'],
] as const;
const widthOf = (text: string) => Math.round(text.length * 13.4 + 52);
/** Uneven on purpose, by slip: how tall, how crooked. */
const CUTS = [[70, -5], [62, 3], [78, 4], [66, -7], [74, 6]] as const;
const LURCHES = { account: 1, trial: 1, update: 1 };
type Slip = readonly [cue: string, x: number, y: number, way: number, reach: number, color: string, late?: number];
const slip = (text: string, i: number, [cue, x, y, way, reach, color, late = 0.125]: Slip) => {
  const [high, crooked] = CUTS[i];
  const wide = widthOf(text);
  const cut = cutBubble({ wide, high, way, reach, square: 7, wobble: 0.09, root: 22, curl: 0.12, seed: i + 2 });
  return `<g transform="translate(${x} ${y})"><g class="bubble" data-cue="${cue}" data-late="${late}"><g class="lurch" data-cue="${cue in LURCHES ? 'groan' : cue}" style="--by:${crooked}deg"><g class="lilt" data-touch="${4 + (i % 3)}" style="--n:${(i * 1.9) % 7}">
<path d="${cut.path}" fill="${PAPER}"/><path d="${cut.path}" fill="${color}" transform="translate(6 6)"/><path d="${cut.path}" fill="none" stroke="${INK}" stroke-width="5.500" stroke-linejoin="round"/>
<rect class="room" x="${cut.x - wide / 2}" y="${cut.y - high / 2}" width="${wide}" height="${high}" fill="none"/><text x="${cut.x + 2}" y="${cut.y + 10}" transform="rotate(${crooked / 2} ${cut.x} ${cut.y})">${text}</text></g></g></g></g>`;
};
const FALLEN = [[874, 285, PAPER], [1124, 238, '#bfe3f2'], [868, 816, '#ffd9a8']] as const;
const falling = (texts: string[]) => FALLEN.map(([x, y, color], i) => [x, y, color, widthOf(texts[i])] as const).map(([x, y, color, wide], i) => `<g transform="translate(${x} ${y})"><g class="drift" style="--n:${i};--side:${i % 2 ? 1 : -1}"><path d="M-${wide / 2} -26L${wide / 2 - 8} -30L${wide / 2} 24L-${wide / 2 - 6} 30Z" fill="${color}" stroke="${INK}" stroke-width="5" stroke-linejoin="round"/><text y="8">${texts[i]}</text></g></g>`).join('');

const spikes = (x: number, y: number, cue: string, size: number) =>
  `<g transform="translate(${x} ${y}) scale(${size})"><g class="thud" data-cue="${cue}">${Array.from({ length: 9 }, (_, i) => `<path d="M-7 -60L7 -62L${i % 2 ? 3 : -3} -${i % 2 ? 98 : 122}Z" transform="rotate(${i * 40 + 12})" fill="${i % 2 ? ORANGE : INK}"/>`).join('')}</g></g>`;
const rings = (x: number, y: number, cue: string, color: string, r: number, again = false) =>
  `<g transform="translate(${x} ${y})" fill="none" stroke="${color}" stroke-width="7">${[0, 0.5, 1].map((late) => `<circle class="ring${again ? ' again' : ''}" data-cue="${cue}" data-late="${late}" r="${r}"/>`).join('')}</g>`;

const DISCS = [['high', 'D', 0], ['b', 'B', 1], ['g', 'G', 2], ['d', 'D', 3]] as const;
const discs = DISCS.map(([cue, letter, i]) => {
  const x = 826 + (i % 2) * 6;
  return `<g transform="translate(${x} ${straight(i, x).toFixed(1)})"><g class="pop" data-cue="${cue}"><g class="disc" data-of="${i}"><path d="${blob(0, 0, 27, 26, i, 0.03, 10)}" fill="${STRINGS[i].color}" stroke="${INK}" stroke-width="6"/><text class="letter" y="11">${letter}</text></g></g></g>`;
}).join('');
const FLYING = [[-376, -150, ORANGE, -14], [-108, -400, AMBER, 8], [6, -436, PAPER, -6], [98, -440, ORANGE, 14], [-112, -236, PAPER, -18]] as const;
const jingles = Array.from({ length: 5 }, (_, i) => `<g transform="rotate(${i * 72 + 18}) translate(0 -65)"><path d="M-17 -9L17 -10L18 9L-16 10Z" fill="${INK}"/><path d="M-12 -4H13M-12 4H13" stroke="${AMBER}" stroke-width="5" stroke-linecap="round"/></g>`).join('');
const pandeiro = `<g class="pandeiro"><path d="${blob(5, 8, 80, 80, 3)}" fill="${INK}" opacity=".18"/><path d="${blob(0, 0, 77, 76, 5)}" fill="${ORANGE}" stroke="${INK}" stroke-width="7"/><path d="${blob(0, 0, 53, 53, 2)}" fill="${PAPER}" stroke="${INK}" stroke-width="5"/>${jingles}<path d="M-34 -14C-26 -32 -10 -38 6 -37" fill="none" stroke="#fff" stroke-width="7" stroke-linecap="round"/></g>`;
const burst = FLYING.map(([dx, dy, color, turn], i) => `<g transform="translate(${PLAYS_AT} 480)"><g class="burst" data-cue="burst" style="--dx:${dx}px;--dy:${dy + 160}px"><g class="bob" style="--n:${i * 1.3}">${note(0, 0, color, turn, 1.1)}</g></g></g>`).join('');

const stars = Array.from({ length: 38 }, (_, i) => ({ i, x: ((i * 419) % 2300) - 500, y: 40 + ((i * 173) % 470) }))
  // Never behind the words.
  .filter(({ x, y }) => x < -120 || x > 640 || y < 90)
  .map(({ i, x, y }) => `<path class="twinkle" style="--n:${(i * 2.3) % 7}" transform="translate(${x} ${y}) scale(${0.5 + (i % 3) * 0.3})" d="M0 -11L3 -3L11 0L3 3L0 11L-3 3L-11 0L-3 -3Z"/>`)
  .join('');
const fireflies = [[780, 640], [1240, 560], [860, 930], [1110, 940], [1320, 640], [1010, 590]].map(([x, y], i) => `<g class="wander" style="--n:${i * 1.3}"><circle cx="${x}" cy="${y}" r="13" fill="${AMBER}" opacity=".22"/><circle cx="${x}" cy="${y}" r="5" fill="#ffe9a8"/></g>`).join('');

/** Who is who on the string: the steady line and yours. */
const TAGS = [['pluck', 846, 486, 176, 44, '#ffb185'], ['pluck', 985, Math.round(straight(0, 985)) + 48, 176, 62, PAPER, 0.5]] as const;

/** The line of the top string on the screen of the phone. */
const TAPPED = `${SCREEN.x} ${SCREEN.y}`;

/** Two names while there are two notes. When they become one, banjo.ts takes both away. */
const tag = (text: string, i: number, [cue, x, y, ...rest]: Slip) => `<g transform="translate(${x} ${y})"><g class="folds">${slip(text, i, [cue, 0, 0, ...rest])}</g></g>`;

/** The strings play themselves once, low to high, and leave the visitor room to answer. */
const invites = DISCS.map(([cue, , i]) => `<g transform="translate(829 ${straight(i, 829).toFixed(1)})"><circle class="ring again" data-cue="${cue}" r="62" fill="none" stroke="${STRINGS[i].color}" stroke-width="9"/></g>`).join('');
const TURN: Slip = ['turn', 850, 704, 32, 122, PAPER];

export const drawScene = ({ slips }: Copy) => `<path class="panel" d="M640 -60L1660 -120L1580 900L700 960Z"/>
<g data-in="rest"><g class="fade" data-cue="moon" fill="#ffedc4">${stars}</g></g>
${drum}
${hill('far', [[-1000, 690], [-420, 640], [60, 672], [380, 610], [640, 636], [900, 566], [1150, 612], [1420, 548], [1760, 590], [2700, 560]], 1)}
${hill('mid', [[-1000, 800], [-300, 758], [180, 790], [560, 716], [840, 748], [1120, 690], [1380, 726], [1700, 664], [2700, 700]], 3)}
<g data-in="cover">${coverNotes}</g>
<g data-in="hush"><g transform="translate(${TAPPED})"><circle class="ring" data-cue="tap" r="52" fill="none" stroke="${ORANGE}" stroke-width="9"/></g></g>
<g data-in="play">${burst}</g>
${headstock}
<g class="strings">${STRINGS.map(string).reverse().join('')}<path class="tone" fill="none" stroke="${ORANGE}" stroke-width="30" stroke-linecap="round"/><path class="tone" fill="none" stroke="${ORANGE}" stroke-width="9" stroke-linecap="round"/></g>
<g data-in="sour">${spikes(1302, 588, 'sour', 1)}${spikes(1010, 712, 'worse', 1.3)}${[[816, 640, -14], [862, 610, 18], [842, 664, 40]].map(([x, y, turn], i) => `<g transform="translate(${x} ${y}) rotate(${turn})"><path class="feather" data-cue="flee" data-late="${i * 0.125}" d="M0 -20C12 -12 12 8 0 20C-10 8 -10 -12 0 -20ZM0 -12V26" fill="${ORANGE}" stroke="${INK}" stroke-width="4" stroke-linejoin="round"/></g>`).join('')}</g>
${hill('near', [[-1000, 966], [-200, 930], [420, 958], [820, 926], [1240, 962], [1660, 920], [2700, 950]], 5)}
<g class="waves" fill="none" stroke-linecap="round">${'<path/>'.repeat(WAVES)}</g>${phone}${bird}${cat}
<g data-in="play">${pandeiro}</g>
<g data-in="play rest" class="keep">${discs}</g>
<g data-in="pile">${(['account', 'trial', 'update'] as const).map((id, i) => slip(slips[id], i, SLIPS[i])).join('')}</g>
<g data-in="hush">${falling([slips.account, slips.trial, slips.update])}</g>
<g data-in="match">${tag(slips.banjen, 1, TAGS[0])}${tag(slips.yours, 3, TAGS[1])}${rings(1000, straight(0, 1000) + 30, 'pluck', PAPER, 90)}${rings(1000, straight(0, 1000), 'one', PAPER, 330)}${rings(1000, straight(0, 1000), 'one', ORANGE, 560)}</g>
<g data-in="rest">${fireflies}<g transform="translate(1090 470)">${[0, 1, 2].map((i) => `<path class="purr" data-cue="purr" data-late="${i * 0.25}" d="M${24 + i * 24} -${16 + i * 9}Q${42 + i * 28} 0 ${24 + i * 24} ${16 + i * 9}" fill="none" stroke="${PAPER}" stroke-width="7" stroke-linecap="round"/>`).join('')}</g>${invites}<g class="turn">${slip(slips.turn, 0, TURN)}</g>${rings(CAST.phone.pile.x, straight(0, CAST.phone.pile.x), 'away', PAPER, 70)}</g>`;
