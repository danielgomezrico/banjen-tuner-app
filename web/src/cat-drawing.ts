import HEAD from './cat-head.json';
import { FACES, shapesOf, type Face, type Pose } from './cat-rig';
import { INK, PAPER, blob, pen } from './ink';

const banjo = `<path d="M-9 -58L-7 -178H7L9 -58Z" class="wood" stroke="${INK}" stroke-width="5" stroke-linejoin="round"/>
${[96, 118, 138, 156].map((y) => pen(`M-7 -${y}H7`, 2.5)).join('')}
<path d="M-8 -176L-15 -190L-13 -224C-6 -234 6 -234 13 -224L15 -190L8 -176Z" class="wood" stroke="${INK}" stroke-width="5" stroke-linejoin="round"/>
${[[-19, -200], [-18, -216], [19, -200], [18, -216]].map(([x, y]) => `<circle cx="${x}" cy="${y}" r="5" fill="${PAPER}" stroke="${INK}" stroke-width="4"/>`).join('')}
<path d="${blob(1.6, 2.4, 65, 65, 2)}" fill="${INK}"/><path d="${blob(0, 0, 60, 60, 1)}" class="rim"/>
${Array.from({ length: 14 }, (_, i) => `<path d="M0 -59V-52" transform="rotate(${(i * 360) / 14})" stroke="${INK}" stroke-width="5"/>`).join('')}
<path d="${blob(0, 0, 49, 49, 4)}" class="skin" stroke="${INK}" stroke-width="4"/>
<path d="M-4.500 -186L-5 44M-1.500 -186V44M1.500 -186V44M4.500 -186L5 44" stroke="${INK}" stroke-width="1.300"/>
<path d="M-13 22H13" stroke="${INK}" stroke-width="5" stroke-linecap="round"/><path d="M-9 44H9L7 62H-7Z" fill="${PAPER}" stroke="${INK}" stroke-width="4" stroke-linejoin="round"/>`;

/** The head of the store art, with 0,0 on the neck. Only what the face feels is drawn anew. */
const traced = ({ ink, paper }: { ink: string; paper: string }) =>
  `<g transform="scale(.33333)">${paper && `<path d="${paper}" fill="${PAPER}"/>`}<path d="${ink}" fill="${INK}" fill-rule="evenodd"/></g>`;
/** The store art has no head under the hat. This is where it ends. */
const SKULL = { from: '-66 -338', dome: 'C-50 -364 -8 -374 18 -352' };
const clips = `<clipPath id="skull"><path d="M-300 100V-430H-72L${SKULL.from}${SKULL.dome}L23 -430H300V100Z"/></clipPath><clipPath id="nose"><path d="M-4 -286H19V-266H-4Z"/></clipPath><clipPath id="muzzle"><path d="M-32 -264L-8 -285H22L40 -270V-240H-32ZM-60 -322H-24V-299H-60Z"/></clipPath>`;
const kept = (part: string) => `<g clip-path="url(#${part})">${traced(HEAD.face)}</g>`;
const eye = (x: number, y: number, wide: number, high: number) => `<path d="${blob(x, y, wide, high, x, 0.02, 10)}" fill="${INK}"/><circle cx="${x + wide * 0.32}" cy="${y - high * 0.38}" r="${wide * 0.4}" fill="${PAPER}"/>`;
const faces: Record<Face, string> = {
  awake: `<g data-part="eyes">${eye(-35, -283, 9, 12)}${eye(21, -297, 8, 11.5)}</g>${kept('muzzle')}`,
  shut: traced(HEAD.face),
  wince: `${pen('M-52 -298L-25 -285L-51 -273', 6.5)}${pen('M37 -309L13 -298L36 -287', 6.5)}${kept('nose')}${pen('M-20 -247q6 -9 12 0t12 0t12 -1t12 -2')}${pen('M-54 -314L-30 -306', 5)}`,
  laugh: `${pen('M-52 -280C-46 -296 -30 -298 -23 -285', 6.5)}${pen('M10 -294C14 -309 29 -311 36 -300', 6.5)}${kept('nose')}<path d="M-24 -262C-8 -255 20 -261 36 -274C40 -246 28 -228 11 -226C-8 -225 -20 -240 -24 -262Z" fill="${INK}" stroke="${INK}" stroke-width="5" stroke-linejoin="round"/><path d="M-9 -238C-2 -248 18 -250 26 -243C22 -234 16 -230 10 -229C2 -229 -4 -232 -9 -238Z" fill="#e2715a"/>${pen('M-58 -312C-52 -322 -40 -324 -32 -318M14 -328C22 -334 32 -332 37 -326', 5)}`,
};
const tie = `<path d="M0 0L-31 -15C-36 -4 -35 8 -28 17ZM0 0L30 -17C37 -7 37 7 30 15Z" fill="${INK}" stroke="${INK}" stroke-width="4" stroke-linejoin="round"/><path d="M-26 -5L-14 -1M-25 7L-13 3M26 -6L14 -1M27 6L14 3" stroke="${PAPER}" stroke-width="2.500" stroke-linecap="round"/><path d="${blob(0, 0, 8, 9, 3)}" fill="${INK}" stroke="${PAPER}" stroke-width="2.500"/>`;

const LINES = `fill="none" stroke="${INK}" stroke-width="4.500" stroke-linecap="round"`;
/** The cat as markup, in a first pose: the page shows it before any script runs. */
export function drawCat(pose: Pose) {
  const shapes = shapesOf(pose);
  const attributes = (part: string) => `data-part="${part}" ${Object.entries(shapes[part]).map(([name, value]) => `${name}="${value}"`).join(' ')}`;
  const path = (part: string, look: string) => `<path ${attributes(part)} ${look}/>`;
  const arm = (side: 'L' | 'R') => `${path(`arm${side}Ink`, `fill="${INK}"`)}${path(`arm${side}Paper`, `fill="${PAPER}"`)}${path(`arm${side}Lines`, LINES)}<g ${attributes(`hand${side}`)}><circle r="1" fill="none"/></g>`;
  return `<defs>${clips}</defs><g ${attributes('root')}>
${path('tailInk', `fill="${INK}"`)}${path('tailPaper', `fill="${PAPER}"`)}<g ${attributes('slung')}>${banjo}</g>
${path('bodyInk', `fill="${INK}"`)}${path('bodyPaper', `fill="${PAPER}"`)}${path('bodyLines', LINES)}
<g class="tilt" ${attributes('head')}><g clip-path="url(#skull)">${traced(HEAD.head)}</g>${pen(`M${SKULL.from}${SKULL.dome}`, 5)}${FACES.map((face) => `<g ${attributes(face)}>${faces[face].replace('data-part="eyes"', attributes('eyes'))}</g>`).join('')}<g ${attributes('hat')}>${traced(HEAD.hat)}</g></g>
<g ${attributes('held')}>${banjo}</g>${arm('L')}${arm('R')}<g ${attributes('tie')}>${tie}</g></g>`;
}
