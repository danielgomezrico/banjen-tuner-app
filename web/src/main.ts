import { drawBanjo } from './banjo';
import { CAST } from './cast';
import { offerApp } from './install';
import score from './score.json';
import type { ScoreFile } from './story/score';
import { playStory } from './story/story';

const { labels, root, apple } = JSON.parse(document.querySelector('#page')!.textContent!);
const story = document.querySelector<HTMLElement>('.story')!;
offerApp(story, apple);
playStory(story, {
  score: score as unknown as ScoreFile,
  cast: CAST,
  draw: drawBanjo(),
  music: Object.fromEntries(score.steps.map(({ id }) => [id, `${root}music/${id}.mp3`])),
  touch: { url: `${root}music/touch.mp3`, notes: 8, slot: 1.2 },
  labels,
});
// The one action stays in reach between the first step and the last, which have their own.
story.querySelector('.ctl.next')!.before(story.querySelector('.get')!);
