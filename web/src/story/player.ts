export type Track = {
  url: string;
  /** Seconds until the track repeats or the next one takes over. */
  length: number;
  /** Second a repeat starts from. */
  loopFrom: number;
  /** Seconds in the file. Past `length`, the last notes only ring out. */
  fileLength: number;
};
/** `blocked`: the browser keeps the page quiet. `starting`: allowed, but nothing to hear yet. */
export type Status = 'blocked' | 'starting' | 'playing';
/** Equal slots, one sound in each. All in seconds. */
export type Sprite = { url: string; slot: number; fileLength: number };
type Voice = { volume: GainNode; next?: number };

/** What MP3 encoding puts before the first sample, in samples. Some browsers remove it. */
const MP3_DELAY = 1105;
const CUT_FADE = 0.12;
const LEAVE_FADE = 0.5;
const REPEAT_FADE = 0.04;
const STEADY_LIMIT = 900;
/** A repeat waits this long, so a track that takes over right then comes first. */
const REPEAT_GRACE = 0.06;

/** Plays one track at a time, in step with a moment of the page's clock. `onChange` runs when its status may be another. */
export function createPlayer(onChange: () => void) {
  let context: AudioContext | undefined;
  let voice: Voice | undefined;
  let request = 0;
  let sleep = 0;
  const loading = new Map<string, Promise<AudioBuffer>>();

  /** Always works inside a tap, a click or a key press. Elsewhere the browser may leave it waiting for one. */
  async function unlock() {
    // Left over from a stop just before, it would put the sound to sleep right after waking it.
    clearTimeout(sleep);
    if (!context) {
      context = new AudioContext({ latencyHint: 'interactive' });
      context.onstatechange = onChange;
    }
    await context.resume().catch(() => {});
    if (context.state !== 'running') return false;
    await steady();
    return true;
  }

  /** Speakers take a moment to start, and until then the context's clock stalls: a track timed by it would come late. */
  async function steady() {
    const giveUp = performance.now() + STEADY_LIMIT;
    let last = timeHeardAt(0);
    let calm = 0;
    while (calm < 4 && performance.now() < giveUp) {
      await new Promise((resolve) => setTimeout(resolve, 40));
      const next = timeHeardAt(0);
      calm = Math.abs(next - last) < 0.012 ? calm + 1 : 0;
      last = next;
    }
  }

  function load(url: string) {
    let buffer = loading.get(url);
    if (!buffer) {
      buffer = fetch(url)
        .then((response) => {
          if (!response.ok) throw new Error(`${url}: ${response.status}`);
          return response.arrayBuffer();
        })
        .then((data) => context!.decodeAudioData(data));
      buffer.catch(() => loading.delete(url));
      loading.set(url, buffer);
    }
    return buffer;
  }

  /** The context time whose sound comes out of the speakers at a moment of `performance.now()`. */
  function timeHeardAt(moment: number) {
    const { currentTime, outputLatency = 0 } = context!;
    const now = performance.now();
    const { contextTime = 0, performanceTime = 0 } = context!.getOutputTimestamp();
    const heardNow = contextTime + (now - performanceTime) / 1000;
    // Right after the context wakes up its timestamp is still the one from before.
    const isFresh = contextTime > 0 && Math.abs(currentTime - outputLatency - heardNow) < 0.1;
    return (isFresh ? heardNow : currentTime - outputLatency) + (moment - now) / 1000;
  }

  function release(old: Voice | undefined, fade: number | null) {
    if (!old) return;
    clearTimeout(old.next);
    if (fade === null) return;
    const now = context!.currentTime;
    old.volume.gain.cancelScheduledValues(now);
    old.volume.gain.setTargetAtTime(0, now, fade / 4);
  }

  /** `startedAt` is on the `performance.now()` clock. `fade`: seconds the previous track takes to go, or null to let its last notes ring. */
  async function play(track: Track, startedAt: number, fade: number | null) {
    const own = ++request;
    clearTimeout(sleep);
    release(voice, fade === null ? null : Math.max(CUT_FADE, fade));
    voice = undefined;
    onChange();
    const buffer = await load(track.url).catch(() => undefined);
    if (!buffer || own !== request || context?.state !== 'running') return;

    const skip = buffer.duration - track.fileLength > 0.005 ? MP3_DELAY / buffer.sampleRate : 0;
    const zero = timeHeardAt(startedAt);
    const span = track.length - track.loopFrom;
    const volume = context.createGain();
    volume.connect(context.destination);
    const mine: Voice = { volume };
    voice = mine;

    const pass = (index: number) => {
      const begins = index ? zero + track.length + (index - 1) * span : zero;
      const from = index ? track.loopFrom : 0;
      const at = Math.max(context!.currentTime, begins + (index ? REPEAT_GRACE : 0));
      const source = context!.createBufferSource();
      const edge = context!.createGain();
      source.buffer = buffer;
      source.connect(edge).connect(volume);
      if (at > begins) {
        edge.gain.setValueAtTime(0, at);
        edge.gain.linearRampToValueAtTime(1, at + REPEAT_FADE);
      }
      source.start(at, skip + from + at - begins);
      const following = zero + track.length + index * span;
      mine.next = window.setTimeout(() => pass(index + 1), (following - context!.currentTime) * 1000);
    };
    const played = context.currentTime - zero - track.length;
    pass(played < 0 ? 0 : 1 + Math.floor(played / span));
    onChange();
  }

  /** One short sound out of a file of many, at once: a touch can't wait for the beat. */
  async function strike(sprite: Sprite, index: number, level: number) {
    if (context?.state !== 'running') return;
    const buffer = await load(sprite.url).catch(() => undefined);
    if (!buffer) return;
    const skip = buffer.duration - sprite.fileLength > 0.005 ? MP3_DELAY / buffer.sampleRate : 0;
    const source = context.createBufferSource();
    const volume = context.createGain();
    volume.gain.value = level;
    source.buffer = buffer;
    source.connect(volume).connect(context.destination);
    source.start(0, skip + index * sprite.slot, sprite.slot);
  }

  function stop() {
    request++;
    release(voice, LEAVE_FADE);
    voice = undefined;
    clearTimeout(sleep);
    sleep = window.setTimeout(() => context?.suspend(), LEAVE_FADE * 1000 + 100);
  }

  function status(): Status {
    if (context?.state !== 'running') return 'blocked';
    return voice ? 'playing' : 'starting';
  }

  function close() {
    request++;
    if (context) context.onstatechange = null;
    clearTimeout(sleep);
    clearTimeout(voice?.next);
    void context?.close();
  }

  return {
    status,
    unlock,
    play,
    strike,
    stop,
    close,
    /** Fetches a track that will be needed soon. */
    prepare: ({ url }: Track | Sprite) => void load(url).catch(() => {}),
  };
}
