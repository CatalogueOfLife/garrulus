#!/usr/bin/env python3
"""Replays the gray-zone prompts of `eval llm-judge --export` against an Ollama server and reports its speed and how
its answers compare with the laptop's and with the gold. Standard library only, so it runs on the GBIF VM as is.

    python3 llm-bench.py prompts-qwen3.5_9b.jsonl                      # the model of the file, localhost:11434
    python3 llm-bench.py prompts.jsonl --model qwen3:30b-a3b --limit 300 --threads 8

The first line of the file holds the model, system prompt and options the laptop used; every other line one
candidate: prompt, the laptop's answer, the trained judge's score and whether the span is gold.
"""
import argparse
import json
import statistics
import sys
import time
import urllib.request


def ask(url, model, system, prompt, options, timeout):
    body = {
        "model": model, "stream": False, "format": "json", "think": False, "options": options,
        "messages": [{"role": "system", "content": system}, {"role": "user", "content": prompt}],
    }
    req = urllib.request.Request(url.rstrip("/") + "/api/chat", data=json.dumps(body).encode(),
                                 headers={"Content-Type": "application/json"})
    t0 = time.monotonic()
    with urllib.request.urlopen(req, timeout=timeout) as r:
        res = json.load(r)
    took = time.monotonic() - t0
    try:
        answer = bool(json.loads(res["message"]["content"]).get("name", False))
    except (ValueError, KeyError, AttributeError):
        answer = False  # unreadable never accepts
    return answer, took, res


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("file")
    p.add_argument("--model", help="Ollama model, default the one of the file")
    p.add_argument("--ollama", default="http://localhost:11434")
    p.add_argument("--limit", type=int, default=0, help="candidates to send, 0 = all")
    p.add_argument("--threads", type=int, help="Ollama num_thread (CPU threads), default Ollama's choice")
    p.add_argument("--ctx", type=int, default=2048, help="Ollama num_ctx, default %(default)s")
    p.add_argument("--timeout", type=float, default=300)
    a = p.parse_args()

    with open(a.file, encoding="utf-8") as f:
        head = json.loads(f.readline())
        rows = [json.loads(line) for line in f if line.strip()]
    if a.limit:
        rows = rows[:a.limit]
    model = a.model or head["model"]
    options = dict(head.get("options", {}))
    options["num_ctx"] = a.ctx
    if a.threads:
        options["num_thread"] = a.threads
    same_model = model == head["model"]

    print(f"{len(rows)} candidates, model {model} at {a.ollama}"
          + ("" if same_model else f" (the laptop's answers are of {head['model']})"), flush=True)
    # one call first: it loads the model, its time is not counted
    _, load, _ = ask(a.ollama, model, head["system"], rows[0]["prompt"], options, a.timeout)
    print(f"model load and first answer: {load:.1f} s", flush=True)

    times, agree, correct, tp, fp, fn = [], 0, 0, 0, 0, 0
    prompt_tokens, eval_tokens = [], []
    for i, r in enumerate(rows, 1):
        answer, took, res = ask(a.ollama, model, head["system"], r["prompt"], options, a.timeout)
        times.append(took)
        prompt_tokens.append(res.get("prompt_eval_count", 0))
        eval_tokens.append(res.get("eval_count", 0))
        agree += answer == r["answer"]
        correct += answer == r["gold"]
        tp += answer and r["gold"]
        fp += answer and not r["gold"]
        fn += (not answer) and r["gold"]
        if i % 50 == 0 or i == len(rows):
            print(f"{i}/{len(rows)}: median {statistics.median(times):.2f} s per candidate", flush=True)

    n = len(rows)
    q = statistics.quantiles(times, n=10) if n >= 10 else [max(times)] * 9
    laptop_correct = sum(r["answer"] == r["gold"] for r in rows)
    print()
    print(f"seconds per candidate: median {statistics.median(times):.2f}, p90 {q[8]:.2f}, mean {statistics.mean(times):.2f}"
          f" ({sum(times) / 60:.1f} min for {n})")
    print(f"tokens per call: prompt {statistics.mean(prompt_tokens):.0f}, answer {statistics.mean(eval_tokens):.0f}")
    print(f"agreement with the laptop's answers: {agree / n:.1%}" + ("" if same_model else " (another model)"))
    print(f"correct against the gold: {correct / n:.1%} (the laptop: {laptop_correct / n:.1%})")
    prec = tp / (tp + fp) if tp + fp else 0
    rec = tp / (tp + fn) if tp + fn else 0
    print(f"on the gray zone alone: precision {prec:.3f}, recall {rec:.3f}")
    print(f"at this speed, 1,000 candidates a day take {statistics.mean(times) * 1000 / 60:.0f} min of this server")
    return 0


if __name__ == "__main__":
    sys.exit(main())
