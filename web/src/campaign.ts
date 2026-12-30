/** Play Console reports campaigns, not buttons. A button in the story counts for the step it was pressed on, from 1. */
export const stepCampaign = (step: number) => `landing-anim-step${step}`;

/** Keeps a link that stays through the story in the campaign of the step on screen. An App Store link has none to change. */
export const followSteps = (link: HTMLAnchorElement, steps: string[]) => (step: string) => {
  link.href = link.href.replace(/landing-anim-step\d+/g, stepCampaign(steps.indexOf(step) + 1));
};
