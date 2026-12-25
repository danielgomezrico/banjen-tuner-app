# Microphone check: what "accurate" means

No test can show that a tuner is always right, so no text in the app, the store or these docs claims it. What can be
shown is that certain mistakes did not happen in a stated number of tests. Write it that way: "0 wrong answers in N
test scenes".

## Mistakes that must never happen

Each must count zero in the acceptance tests (`Acceptance*Test`), judged at every screen tick against a synthesiser
that knows the truth.

- The wrong direction: "Too low" for a string that is high, or the reverse.
- "Too low" / "Too high" for a string that is in tune, and "Right there" for one that is not.
- "In tune" for a string that did not earn it: another string, the app's own tone, a hum, a voice.
- Any advice while no string sounds, or after the string has stopped.
- A turn word ("Tighten" / "Loosen") for a note more than 100 cents from the tapped string.
- The name of a string that was not plucked.

When the app is not sure, it says nothing or says why (`MicHint`). A missed pluck with a reason is acceptable. A wrong
word is not: "Tighten" on a string that is already high can break it.

## Goals that may have exceptions

- First words about 0.2 s after the pluck (median), about 0.3 s for 19 of 20 plucks.
- Every pluck that is clear enough gets an answer; every other one gets a reason.
- "In tune" is given within 10 cents and is taken back beyond 13.
- The level dots react at once, before any words.

## What the tests do not cover

The scenes are synthetic. Before a release, check these with a real banjo on a recent Android phone, an old one and an
iPhone:

1. The way in, "Not now", the system question refused once and twice, allowed later in Settings, and the return to the app.
2. Each string 30 cents low, 30 cents high and in tune, plucked softly and firmly, at arm's length.
3. The string next to the tapped one; a strum; a pluck while the last string still rings.
4. The phone speaker and wired headphones: the tone alone must never bring up "In tune".
5. A phone call, the microphone switch of the system, another app that records.
6. Talking, a fan and a television, with no string played.
7. The largest text size and a screen reader.
