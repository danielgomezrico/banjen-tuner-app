import { drawBanjo } from './banjo';
import { followSteps } from './campaign';
import { CAST } from './cast';
import { offerApp } from './install';
import { bindLanguageLinks, isRootPath, localizeRoot, offerLanguage } from './languages';
import score from './score.json';
import { describeSteps } from './speak';
import type { ScoreFile } from './story/score';
import { playStory } from './story/story';

const { labels, root, apple, pages } = JSON.parse(document.querySelector('#page')!.textContent!);
const story = document.querySelector<HTMLElement>('.story')!;
bindLanguageLinks();
const swapped = isRootPath() ? await localizeRoot(story, pages, root) : undefined;
if (!isRootPath()) offerLanguage(story.querySelector('.own')!, pages, root);
offerApp(story, swapped?.apple ?? apple);
const describe = describeSteps(story);
const follow = followSteps(story.querySelector('[data-dock]')!, score.steps.map(({ id }) => id));
playStory(story, {
  score: score as unknown as ScoreFile,
  cast: CAST,
  draw: drawBanjo(),
  music: Object.fromEntries(score.steps.map(({ id }) => [id, `${root}music/${id}.mp3`])),
  touch: { url: `${root}music/touch.mp3`, notes: 8, slot: 1.2 },
  labels: swapped?.labels ?? labels,
  onStep(step, by) {
    describe(step, by);
    follow(step);
  },
});
