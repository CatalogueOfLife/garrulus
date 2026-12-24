# ADR-0018: Finder helpers on other machines

Date: 2026-12-24. Status: accepted. Built and off: `garrulus.finder.helpers` is blank, and then nothing changes.

## Context

Can name finding run on another machine, as Immich lets a laptop run its machine learning? One could already point
`garrulus.finder.url` at a finder service, but that sends every document there: when that machine sleeps, all name finding
waits. And nothing noticed when the service was another finder (another release's dictionary, an older build).

What name finding costs (measured 2026-12-24, 276 corpus documents of 20,000 characters and more, gnfinder included, small
dictionary): 0.12 s a document in process, 0.16 s through a finder service on the same machine. An abstract takes a few
milliseconds. So today's queue does not wait for the finder but for other people's servers, one request at a time per host.
The finder matters when its configuration changes and every work is read again (`REPROCESS_NAMES`): about 340,000 full
texts, some 12 hours of one core, less with several workers.

## Decisions

- **Helpers beside the in-process finder.** `garrulus.finder.helpers` (`URL=calls at once,...`) names finder services that
  take long documents off the indexer. The in-process finder stays: whatever a helper does not answer (asleep, busy, slow,
  another finder, an error) it finds within the same task. No attempt is used, nothing is deferred and nothing is lost when
  a laptop is closed. `garrulus.finder.url` keeps its meaning (everything goes there, an outage makes the tasks wait), and
  with it the helpers are ignored.
- **Only long documents** (`garrulus.finder.helper-min-chars`, 20,000): for an abstract the round trip costs more than it saves.
- **Only the same finder.** Name, version, `configHash` and `dictionaryKey` have to equal the in-process finder's. Each call
  names them (`expect`; the service answers 409 otherwise, before it reads the document) and each answer is checked again.
  The version is the project's (`0.1.0-SNAPSHOT` for every build) and gnfinder's is in none of the four, so before use
  both finders also read a short fixed text, rejected candidates included, and have to find the same with the same scores.
  That shows another gnfinder and most changes of the code; it does not prove that two builds are equal. Build the helper
  from the deployed commit.
- **A bounded wait.** The check has 5 s, a document `garrulus.finder.helper-timeout` (1m), the whole exchange included. A
  helper that failed rests for 5 minutes. So a machine that falls asleep costs the documents on their way there one minute at
  most and the next ones nothing, then one document 5 s every 5 minutes. A helper that was silent for a minute is checked again before it gets a text.
- **The service is not open.** `finder-service` listens on a loopback address, or it has a token
  (`FINDER_SERVICE_TOKEN`, sent as `Authorization: Bearer`); without one it refuses to start on any other address. HTTP is
  not encrypted, so between machines it goes through an SSH tunnel.
- **No new queue, no new state.** Helpers are not in the service register (ADR-0015): a sleeping laptop is no outage and
  should not look like one on the Status page. The indexer logs each change of a helper's state.

## What is sent

The whole text of the document as the finder reads it, also of articles whose text Garrulus may not keep (closed PDFs, the
institutional route, ZOBODAT) and only reads for its names. The service keeps nothing: the text is in memory for the call, in
no file and no log. Still, a helper has to be a machine under our own control, never someone else's service: ZOBODAT's
agreement (ADR-0017) says that its PDFs are not passed on, and the institutional route rests on terms for our own use.
Markus agreed on 2026-12-24 that his laptop may be a helper, for closed PDFs and ZOBODAT texts too.

## Why the indexer itself stays single

Running a second indexer on the laptop looks simpler and is not. The indexer assumes it is alone: at start it requeues
every RUNNING task, and the pace per host (robots.txt, 5 s between requests, ZOBODAT's one a second), the daily budgets and
the service register are in its memory. Two of them would ask a journal's site twice as fast and take each other's tasks
away. The database and the text store would have to be reachable from outside too. The finder has none of this: text in, names out.

## Consequences

- It pays off for a finder rollout or a large reprocessing, not for the daily harvest or a backfill, whose time goes into
  polite requests. With today's queue leave it off.
- A helper frees a processor of the server, it does not add workers. To gain more, raise `GARRULUS_INDEXER_WORKERS` for the
  rollout, and know that all of them run in process while the helper is away.
- After an XR switch a helper needs the new dictionary file: the service loads it from its folder when the indexer first
  asks for it. Until the file is there the helper rests.
