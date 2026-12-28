/** Tells when the story starts or stops being in front of the visitor. */
export function watchPresence(story: HTMLElement, signal: AbortSignal, tell: (present: boolean) => void) {
  let inView = true;
  const report = () => tell(inView && !document.hidden);
  document.addEventListener('visibilitychange', report, { signal });
  const observer = new IntersectionObserver(
    ([entry]) => {
      inView = entry.intersectionRatio >= 0.5;
      report();
    },
    { threshold: 0.5 },
  );
  observer.observe(story);
  signal.addEventListener('abort', () => observer.disconnect());
}
