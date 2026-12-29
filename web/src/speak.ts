/** Tells who does not see the picture what is in it, and says a step aloud when the visitor went there. */
export function describeSteps(story: HTMLElement) {
  const scene = story.querySelector('.scene')!;
  const said = story.querySelector('.said')!;
  return (step: string, by: 'auto' | 'visitor') => {
    const article = story.querySelector<HTMLElement>(`[data-step-id="${step}"]`)!;
    const picture = article.dataset.scene!;
    scene.setAttribute('aria-label', picture);
    // The story moving on by itself must not talk over what is being read.
    if (by === 'visitor') said.textContent = [...article.querySelectorAll('[data-words],.line:not(a)')].map((text) => text.textContent).concat(picture).join(' ');
  };
}
