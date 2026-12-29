import { execFile } from 'node:child_process';
import { promisify } from 'node:util';

const run = promisify(execFile);

/** Opens a page, hands it to `use`, and closes it. The only code of these checks that knows which browser it is. */
export async function browse(url, name, { flags = '', size } = {}, use) {
  const session = `banjen-${process.pid}-${name}`;
  const env = { ...process.env, BROWSER_SESSION: session, CHROME_DEVTOOLS_AXI_SESSION: session, CHROME_DEVTOOLS_AXI_CHROME_ARGS: flags };
  const call = async (...args) => (await run('browser', ['chrome', ...args], { env, timeout: 90_000, maxBuffer: 2 ** 26 })).stdout;
  try {
    // A browser that has just started has no tab yet: a page that loads slower than the tab appears fails to open.
    await call('open', 'about:blank');
    if (size) await call('resize', ...size.split('x'));
    await call('open', url);
    return await use({
      async run(js) {
        const answer = await call('eval', `async () => JSON.stringify((await (${js})()) ?? null)`);
        let value = /^result: (.*)$/m.exec(answer)?.[1];
        if (value === undefined) throw new Error(answer.slice(0, 400));
        while (typeof value === 'string') value = JSON.parse(value);
        return value;
      },
      press: (key) => call('press', key),
      picture: (path) => call('screenshot', path),
    });
  } finally {
    await call('stop').catch(() => {});
  }
}

export const visit = (url, name, js, options) => browse(url, name, options, (page) => page.run(js));

/** Runs the checks a few at a time, as more browsers than that slow each other down, and ends with what failed. */
export async function check(parts, atOnce = 2) {
  const waiting = [...parts];
  let failed = false;
  const expect = (what, ok, seen) => {
    failed ||= !ok;
    console.log(`${ok ? 'ok  ' : 'FAIL'} ${what}${ok ? '' : `: ${JSON.stringify(seen)}`}`);
  };
  await Promise.all(Array.from({ length: atOnce }, async () => {
    for (let part = waiting.shift(); part; part = waiting.shift()) {
      await part(expect).catch((error) => expect(`${part.name || 'a part'} runs to the end`, false, String(error).slice(0, 400)));
    }
  }));
  process.exitCode = failed ? 1 : 0;
}
