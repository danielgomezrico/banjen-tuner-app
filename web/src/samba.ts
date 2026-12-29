import score from './score.json';

type Voice = keyof typeof score.samba.strokes;
const { from, swing, strokes } = score.samba;
const enters: Record<string, Partial<Record<Voice, string>>> = score.samba.enter;
const REST = '.';
/** Beats since the last stroke of a voice that has not played yet: its sound is long gone. */
const LONG_AGO = 99;

/** The stroke a voice of the samba just gave and the one it is about to give, in beats. soundtrack.py plays the same ones. */
export function strokesAround(step: string, voice: Voice, beat: number) {
  const cue = enters[step]?.[voice];
  if (!cue) return;
  const first = (score.steps.find(({ id }) => id === step)!.cues as unknown as Record<string, number>)[cue];
  const pattern = strokes[voice];
  const at = (n: number) => ({ beat: from + n / 4 + swing[((n % 4) + 4) % 4], stroke: pattern[((n % pattern.length) + pattern.length) % pattern.length] });
  const isPlayed = (n: number) => from + n / 4 >= first && at(n).stroke !== REST;
  const here = Math.floor((beat - from) * 4) + 1;
  let [before, after] = [here, here];
  while (from + before / 4 >= first && !(isPlayed(before) && at(before).beat <= beat)) before--;
  while (!(isPlayed(after) && at(after).beat > beat)) after++;
  const last = isPlayed(before) ? at(before) : undefined;
  return { since: last ? beat - last.beat : LONG_AGO, stroke: last?.stroke ?? REST, until: at(after).beat - beat };
}
