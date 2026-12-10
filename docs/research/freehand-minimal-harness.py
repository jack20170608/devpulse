#!/usr/bin/env python3
"""freehand-minimal-harness.py — a small replica of Freehand's core design.

Three invariants (see docs/research/freehand-agent-harness.md §3):

  1. one loop: no planner, subagent or tool router;
  2. one editable transcript file on disk: the model may rewrite it, and the
     next turn sends the model's version;
  3. one meter line per turn: context size, tokens, cost (when priced) and time.

Only the OpenAI-compatible /chat/completions endpoint and the Python standard
library are used, so there is nothing to install.

Usage:

  export FREEHAND_BASE_URL=https://api.openai.com/v1   # or any compatible base
  export FREEHAND_API_KEY=sk-...
  export FREEHAND_MODEL=gpt-5
  python3 docs/research/freehand-minimal-harness.py "fix the failing test"

  python3 docs/research/freehand-minimal-harness.py --demo   # offline scripted run
  python3 docs/research/freehand-minimal-harness.py --session <id> "continue"

Set FREEHAND_PRICE_IN / FREEHAND_PRICE_OUT (USD per 1M tokens) to show cost;
without them the meter reports tokens only, like Freehand does for unknown models.

The transcript lives in ./.freehand-replica/sessions/<id>/transcript.json and
bash commands run in the current working directory.
"""

import argparse
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request
import uuid
from pathlib import Path

PROMPT = """You are a coding agent. You run inside a minimal framework: one loop that sends this conversation to you, executes the tools you call, and appends their results. Nothing else is decided for you. How you approach the task, how you use your context, and so on are all yours to manage. We do not restrict how you complete the task; your goal is to complete it as efficiently and accurately as possible, giving it your best effort.

Tool: bash.

Your editable context is stored in {transcript_path}. The framework writes it after every turn. You can edit it to remove, shorten or reorganize anything; if the file changes, your version is what gets sent next.

After each turn the framework appends one line with the turn number, the current context size, tokens and cost so far, and elapsed time. When the task is done, reply without calling a tool: that reply ends the task, so say what was produced and where."""

BASH_TOOL = {
    "type": "function",
    "function": {
        "name": "bash",
        "description": "Run a bash command in the working directory and return its exit code and combined stdout/stderr.",
        "parameters": {
            "type": "object",
            "properties": {
                "command": {"type": "string", "description": "The bash command to run."},
                "timeout_s": {
                    "type": "number",
                    "description": "Seconds before the command is killed; defaults to 120.",
                },
            },
            "required": ["command"],
        },
    },
}

MAX_OUTPUT = 20_000


def run_bash(command, timeout_s, cwd):
    timeout = timeout_s or 120
    try:
        proc = subprocess.run(
            ["bash", "--noprofile", "--norc", "-c", command],
            cwd=cwd,
            capture_output=True,
            text=True,
            timeout=timeout,
        )
        code = proc.returncode
        output = (proc.stdout or "") + (proc.stderr or "")
    except subprocess.TimeoutExpired as exc:
        output = (exc.stdout or "") + (exc.stderr or "")
        if isinstance(output, bytes):
            output = output.decode("utf-8", "replace")
        code = 124
        output += f"\n[timeout after {timeout}s]"
    except OSError as exc:
        return f"exit_code=1\n[bash error] {exc}"
    if len(output) > MAX_OUTPUT:
        output = output[:MAX_OUTPUT] + f"\n[... truncated {len(output) - MAX_OUTPUT} chars]"
    return f"exit_code={code}\n{output}"


def load(path):
    if not path.exists():
        return []
    return json.loads(path.read_text(encoding="utf-8"))


def save(path, messages):
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(messages, ensure_ascii=False, indent=2), encoding="utf-8")
    os.replace(tmp, path)


def call_model(base_url, api_key, model, messages):
    body = json.dumps(
        {"model": model, "messages": messages, "tools": [BASH_TOOL], "tool_choice": "auto"}
    ).encode()
    request = urllib.request.Request(
        base_url.rstrip("/") + "/chat/completions",
        data=body,
        headers={
            "Content-Type": "application/json",
            "Authorization": f"Bearer {api_key}",
        },
    )
    try:
        with urllib.request.urlopen(request, timeout=600) as response:
            return json.load(response)
    except urllib.error.HTTPError as exc:
        detail = exc.read().decode("utf-8", "replace")[:2000]
        raise RuntimeError(f"HTTP {exc.code}: {detail}") from exc


def demo_model(messages):
    """A scripted fake model so the loop can be exercised without a network."""
    if not any(message.get("role") == "tool" for message in messages):
        command = "echo hello from freehand-minimal; pwd; echo $((6 * 7))"
        return {
            "choices": [
                {
                    "message": {
                        "role": "assistant",
                        "content": None,
                        "tool_calls": [
                            {
                                "id": "call_demo_1",
                                "type": "function",
                                "function": {
                                    "name": "bash",
                                    "arguments": json.dumps(
                                        {"command": command, "timeout_s": 10}
                                    ),
                                },
                            }
                        ],
                    }
                }
            ],
            "usage": {"prompt_tokens": 120, "completion_tokens": 40},
        }
    return {
        "choices": [
            {
                "message": {
                    "role": "assistant",
                    "content": "Demo finished. The transcript now holds the bash call, its output and a meter line.",
                }
            }
        ],
        "usage": {"prompt_tokens": 180, "completion_tokens": 25},
    }


def cost_of(usage):
    price_in = os.environ.get("FREEHAND_PRICE_IN")
    price_out = os.environ.get("FREEHAND_PRICE_OUT")
    if price_in is None or price_out is None:
        return None
    return (
        usage.get("prompt_tokens", 0) * float(price_in)
        + usage.get("completion_tokens", 0) * float(price_out)
    ) / 1_000_000


def meter_line(turn, messages, usage, totals, started):
    cached = (usage.get("prompt_tokens_details") or {}).get("cached_tokens", 0)
    cost = cost_of(usage)
    if cost is not None:
        totals["cost"] += cost
    money = f"${cost:.4f} (total ${totals['cost']:.4f})" if cost is not None else "$n/a"
    size = len(json.dumps(messages, ensure_ascii=False))
    return (
        f"[turn {turn}] context {size:,} chars | "
        f"prompt {usage.get('prompt_tokens', 0):,} (cached {cached:,}) | "
        f"completion {usage.get('completion_tokens', 0):,} | {money} | "
        f"{time.time() - started:.0f}s"
    )


def run(task, session, demo):
    root = Path.cwd()
    transcript = root / ".freehand-replica" / "sessions" / session / "transcript.json"
    transcript.parent.mkdir(parents=True, exist_ok=True)
    messages = load(transcript)
    if not messages:
        prompt = PROMPT.format(transcript_path=transcript.resolve())
        messages = [
            {"role": "system", "content": prompt},
            {"role": "user", "content": task},
        ]
        save(transcript, messages)

    if demo:
        base_url, api_key, model = "", "", "demo"
    else:
        base_url = os.environ.get("FREEHAND_BASE_URL", "https://api.openai.com/v1")
        api_key = os.environ.get("FREEHAND_API_KEY") or os.environ.get("OPENAI_API_KEY")
        model = os.environ.get("FREEHAND_MODEL")
        if not api_key or not model:
            print("Set FREEHAND_API_KEY (or OPENAI_API_KEY) and FREEHAND_MODEL.", file=sys.stderr)
            return 2

    print(f"[session] {transcript}")
    print(f"[model] {model}")
    started = time.time()
    totals = {"cost": 0.0}
    turn = 0

    while True:
        turn += 1
        messages = load(transcript)  # the model may have rewritten the file
        try:
            data = demo_model(messages) if demo else call_model(base_url, api_key, model, messages)
        except Exception as exc:  # network, auth, or API error: stop, keep the file
            print(f"[error] {exc}", file=sys.stderr)
            return 1

        message = data["choices"][0]["message"]
        usage = data.get("usage") or {}
        messages.append(message)
        save(transcript, messages)

        tool_calls = message.get("tool_calls") or []
        if not tool_calls:
            meter = meter_line(turn, messages, usage, totals, started)
            messages.append({"role": "system", "content": meter})
            save(transcript, messages)
            print(meter)
            print(message.get("content") or "")
            return 0

        results = []
        for call in tool_calls:
            name = call["function"]["name"]
            try:
                args = json.loads(call["function"].get("arguments") or "{}")
            except json.JSONDecodeError:
                args = {}
            if name == "bash":
                command = args.get("command") or ""
                print(f"[bash] $ {command}")
                output = run_bash(command, args.get("timeout_s"), root)
            else:
                output = f"exit_code=1\n[unknown tool: {name}]"
            results.append({"role": "tool", "tool_call_id": call["id"], "content": output})

        messages = load(transcript)  # honor edits made while the tools ran
        messages.extend(results)
        meter = meter_line(turn, messages, usage, totals, started)
        messages.append({"role": "system", "content": meter})
        save(transcript, messages)
        print(meter)


def main():
    parser = argparse.ArgumentParser(description="Minimal Freehand-style agent harness")
    parser.add_argument("task", nargs="*", help="task text; omit when resuming with --session")
    parser.add_argument("--session", help="session id to resume or create")
    parser.add_argument("--demo", action="store_true", help="run offline with a scripted model")
    args = parser.parse_args()

    task = " ".join(args.task)
    if not task and not args.session:
        parser.error("give a task, or --session <id> to resume")
    session = args.session or (f"demo-{uuid.uuid4().hex[:6]}" if args.demo else uuid.uuid4().hex[:8])
    return run(task, session, args.demo)


if __name__ == "__main__":
    sys.exit(main())
