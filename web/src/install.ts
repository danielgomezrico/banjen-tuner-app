/** Sends each phone to its own store: `data-store` holds the App Store's link, `apple` what the first one says then. Android Chrome can install the Play app without leaving the page, once it says so. */
type InstallEvent = Event & { prompt(): Promise<void> };

export function offerApp(story: HTMLElement, apple?: string) {
  // iPads call themselves Macs; only the touch screen gives them away.
  if (/iPhone|iPad|iPod/.test(navigator.userAgent) || (/Macintosh/.test(navigator.userAgent) && navigator.maxTouchPoints > 1)) {
    // Without a listing there, the page only speaks of Android.
    if (!apple) return;
    for (const link of story.querySelectorAll<HTMLAnchorElement>('[data-store]')) link.href = link.dataset.store!;
    story.querySelector('[data-step-id="cover"] [data-store]')!.textContent = apple;
    return;
  }
  let install: InstallEvent | undefined;
  addEventListener('beforeinstallprompt', (event) => {
    install = event as InstallEvent;
  });
  document.addEventListener('click', (event) => {
    if (!install || !(event.target as Element).closest('[data-store]')) return;
    event.preventDefault();
    // Chrome lets one event ask once; the next press goes to the store page.
    install.prompt();
    install = undefined;
  });
}
