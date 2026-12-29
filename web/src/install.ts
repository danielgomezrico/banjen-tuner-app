/** Sends each phone to its own store. Android Chrome can install the Play app without leaving the page, once it says so. */
type InstallEvent = Event & { prompt(): Promise<void> };
type Apple = { url: string; cover: string };

export function offerApp(story: HTMLElement, apple?: Apple) {
  // iPads call themselves Macs; only the touch screen gives them away.
  if (/iPhone|iPad|iPod/.test(navigator.userAgent) || (/Macintosh/.test(navigator.userAgent) && navigator.maxTouchPoints > 1)) {
    // Without a listing there, the page only speaks of Android.
    if (!apple) return;
    for (const link of story.querySelectorAll<HTMLAnchorElement>('[data-store]')) link.href = apple.url;
    story.querySelector('[data-step-id="cover"] [data-store]')!.textContent = apple.cover;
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
