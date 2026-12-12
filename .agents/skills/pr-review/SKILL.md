---
name: pr-review
description: Canonical PR orchestrator — Draft through Ready on current HEAD. Use when implementing on, pushing to, continuing, or finishing any open pull request; run INVENTORY through RESOLVE proactively whenever the PR or its review threads may have changed.
---

# PR orchestrator

Constitutional invariants: **this skill** (section below). Project pointer:
[`AGENTS.md`](../../../AGENTS.md).
Template: [`.github/pull_request_template.md`](../../../.github/pull_request_template.md).
Public replies: [public-git-text](../public-git-text/SKILL.md).
Verification: [code-change-verification](../code-change-verification/SKILL.md).
New PR setup: [git-workflow](../git-workflow/SKILL.md).

This skill is the **only** canonical end-to-end PR procedure. Do not add
parallel PR-management skills. Load it only when working a pull request.

## Constitutional invariants

Keep every pull request in **Draft** until gates on the **current PR HEAD**
are satisfied.

- Evaluate every PR against its **current PR HEAD**; new commits invalidate
  prior reviews and checks that do not apply to that HEAD.
- Every reviewer or Copilot **code** finding is mandatory: investigate; fix
  or reject with evidence; push when needed; post a disposition reply
  (**what + why**); resolve only after that reply. Do not resolve unanswered
  or unexamined threads. Silent resolve is forbidden.
- **Reply before resolve:** never mark a conversation resolved without a
  disposition reply on that thread first.
- **Proactive loop:** when write-capable on a PR, run **INVENTORY** through
  **RESOLVE** after each push and when new review feedback appears.
- Reviewer findings that contradict maintainer policy in `AGENTS.md` (and
  documents it links) may be rejected with evidence when non-security; never
  dismiss security/compliance findings via adapter policy alone.
- **Live GitHub PR state is authoritative** over local memory or ledgers.
- During a review cycle, **only the PR orchestrator** mutates GitHub PR
  metadata (body, draft/ready, replies, resolution, reviewer requests).
  Independent reviewers are read-only.
- Copilot overview with **Findings: None** / footer-only noise: short reject;
  not a merge blocker. Findings ≥ 1: treat the inline threads.
- When runtime behavior may change, keep Draft until the user
  **explicitly confirms success in the current conversation** after a real
  HabiTV test.
- Merge / Ready require separate explicit user authorization.

## Operating model

```text
project pointer (AGENTS.md)
    → this orchestrator
    → deterministic scripts
    → live GitHub reconciliation
    → independent review (read-only)
    → bounded feedback loop
    → explicit Ready gate
```

Mechanical facts (HEAD SHA, thread counts, body markers, check names) come
from scripts and `gh` — not from model memory.

## Single-writer rule

During a review cycle for one PR, **only the orchestrating agent** may:

- edit PR title/body or Draft/Ready;
- post disposition replies on review threads;
- resolve threads;
- request reviewers;
- post **reviewer-trigger comments**.

**Independent reviewers** (subagents, Copilot, humans as consulted) are
**read-only** on GitHub. They may inspect diff, tests, and context and
return findings. They must not post duplicate PR comments, resolve threads,
change PR metadata, request reviewers, post reviewer-trigger comments,
or merge.

The orchestrator deduplicates, adjudicates, batches fixes, publishes,
replies, resolves, posts reviewer-trigger comments, and reconciles live
state.

## Local durable state (resumability)

Store operational metadata only under `agent_space/pr-<number>/` (gitignored).
Never commit it. Never cite it in public git text.

Live GitHub state **overrides** stale local files.

Example `state.json` shape:

```json
{
  "repository": "Mika3578/habitv",
  "pr_number": 0,
  "base": "develop",
  "head_sha": "",
  "review_round": 1,
  "review_head": "",
  "findings": [
    {
      "id": "thread-or-comment-id",
      "source": "copilot|human|bot",
      "classification": "BLOCKING",
      "disposition": "FIXED",
      "fix_commit": "",
      "validation": "pass|fail|pending",
      "replied": true,
      "resolved": true
    }
  ]
}
```

No credentials, tokens, or session data.

## Authorization

**Read-only:** chat that only names a PR or branch (status questions,
explanations) may SNAPSHOT + INVENTORY and report. No publish, reply,
or resolve.

**Write-capable through RESOLVE** for **that PR only** when the user
gives **explicit action intent** (address / finish / review / fix this
PR, prepare for final review) **or** when implementation on that head
is already authorized in the same task (commits, fixes, validation, CI
on the PR branch):

- live INVENTORY and classification on current HEAD;
- adjudicate; fix or reject with evidence; verify; publish;
- concise disposition replies on existing threads (**what + why**);
  resolve **only after** that reply is posted and verified;
- LIVE_RECONCILE until zero actionable unresolved **code** threads or
  a documented escalation.

Once write-capable, do not wait for a second "finish this PR" phrase
before closing open actionable **code** threads.

**Explicit Ready prep:** **finish this PR** / **prepare this PR for
final review** runs **FINAL_REVIEW** and the **READY_GATE** checklist
on the same PR. Completing READY_GATE criteria is **not** permission to
leave Draft. Marking Ready requires a separate explicit user phrase
(for example: mark Ready, or finish and mark Ready).

Still requires separate approval: merge, mark Ready, unrelated
issues/PRs, branch deletion, unrelated force operations, creating GitHub
issues (unless explicitly authorized).

Agents must never enable auto-merge, never merge, and never approve the
`merge-develop` environment deployment. Never treat CodeRabbit `APPROVED`
as merge authorization. Do not request Copilot before Ready.

## Proactive trigger

When write-capable on a PR: at session start on that task, after every
push to the PR head, and after any known new review submission:

1. SNAPSHOT + INVENTORY (live GitHub — never stale memory).
2. If unresolved actionable **code** threads exist, continue
   ADJUDICATE → FIX_BATCH → VERIFY → PUBLISH → REPLY → RESOLVE before
   unrelated work or a "done" report.

## Orchestration phases

```text
INTAKE → SNAPSHOT → INVENTORY → ADJUDICATE → FIX_BATCH → VERIFY
    → PUBLISH → REPLY → RESOLVE → LIVE_RECONCILE → FINAL_REVIEW → READY_GATE
```

| Phase | Purpose |
|-------|---------|
| INTAKE | Confirm repo, PR number, user scope, risk tier, round number |
| SNAPSHOT | Record `REVIEW_HEAD=<40-char SHA>`; run [`scripts/pr-gh-snapshot.sh`](../../../scripts/pr-gh-snapshot.sh) (or `.ps1`) |
| INVENTORY | Classify all feedback surfaces (see below) |
| ADJUDICATE | Assign disposition per finding; deduplicate |
| FIX_BATCH | Implement accepted fixes in one coherent batch |
| VERIFY | Run applicable validation ([code-change-verification](../code-change-verification/SKILL.md)) |
| PUBLISH | Commit/push; confirm remote HEAD contains fixes |
| REPLY | Concise disposition in **existing** thread: what was done and **why** (fix + SHA/evidence, or reject + rationale). Required before RESOLVE |
| RESOLVE | Only after REPLY is visible on the thread. GraphQL/REST resolve; re-query `isResolved` (not `isOutdated`). Never resolve a reply-less thread |
| LIVE_RECONCILE | Full live PR fetch before claiming cleanliness |
| FINAL_REVIEW | One independent review on exact current HEAD (tier-dependent) |
| READY_GATE | All gates on current HEAD; report readiness; mark Ready only with explicit user phrase |

## Finding lifecycle

```text
DISCOVERED → EVALUATED → FIXED | REJECTED | DUPLICATE | FOLLOW_UP
    → VALIDATED → PUBLISHED → REPLIED → RESOLVED
```

Editing a file does **not** complete a finding.

**FIXED (valid):** fix → validate → publish → verify on remote HEAD →
**reply with disposition + why** → resolve → confirm `isResolved=true`.

**REJECTED (invalid):** technical evidence → **reply with rationale** →
resolve → confirm.

**DUPLICATE:** map to canonical thread/finding; reply on the duplicate
pointing at the canonical thread; resolve only after that reply.

**Hard rule:** `RESOLVED` requires a prior disposition **REPLY** on that
thread. Marking resolved without a reply (silent resolve) is forbidden,
even when the code change already landed.

**FOLLOW_UP:** legitimate but out of scope — record locally; open a GitHub
issue only when authorized; do not expand the PR.

## Classification vocabulary

| Class | Meaning |
|-------|---------|
| `BLOCKING` | Must fix or reject with evidence before Ready |
| `NON_BLOCKING` | May defer with documented reason if policy allows |
| `INVALID` | Reject with concise technical reason |
| `DUPLICATE` | Same concern as an existing thread |
| `FOLLOW_UP` | Out of scope for this PR |

Review tools supply evidence; the orchestrator adjudicates. Do not implement
every AI suggestion blindly.

## Batch fixes (default)

```text
collect complete round → adjudicate all → fix accepted batch
    → validate → publish once → reply → resolve eligible threads
    → request next substantive review once
```

Do not loop: one bot comment → one commit → one review request.

Exceptions: urgent blockers or findings that change implementation strategy.

## HEAD-bound review rounds

At SNAPSHOT set `REVIEW_HEAD` to the live PR HEAD.

Before reporting a clean review, green eligibility, or Ready: fetch HEAD
again. If `current HEAD != REVIEW_HEAD`, the round is stale — re-run
invalidated gates. Never report historical reviews as current.

Track `review_round` in local state. Increment when HEAD changes materially
after a published fix batch.

## Bounded review loops

If ~3 correction rounds target the same root rule/design area without
stability, **escalate**: question the condition, layer, or architecture;
restate policy instead of patching endlessly. This is not permission to
ignore valid defects.

## Risk-proportional independent review

Pick the **smallest** tier that safely covers the diff.

| Tier | Typical scope | Independent review |
|------|---------------|------------------|
| LIGHTWEIGHT | Formatting, spelling, non-semantic docs | Self-review acceptable |
| ORDINARY | Normal code, providers, tests, ordinary CI/config | One fresh-context independent review |
| HIGH_RISK | Credentials, process execution, updater/security, packaging/runtime, major Maven/JDK, shared cross-provider logic | Stronger independent coverage |

Independent reviewers must not inherit the implementer's conclusions.
Launch with fresh context and diff evidence only.

## Agent-owned reviewer triggering

When write-capable on a named PR, the orchestrator **must** post the
next appropriate reviewer-trigger comment. Do not ask the maintainer to
type routine review commands.

| Command | When |
|---------|------|
| `@coderabbitai review` | After an ordinary published fix batch if CodeRabbit has no clean result on the new HEAD |
| `@coderabbitai full review` | Before Draft → Ready: required CI green and ordinary Draft findings closed |
| `/q review` plus `<!-- habitv-head:<40-char-sha> -->` | After CodeRabbit Draft stabilization on the current HEAD (Amazon Q) |
| `@sourcery-ai review` | After Amazon Q findings are closed; HIGH_RISK or extra opinion; quota allowing |
| Copilot (`request_copilot_review`) | **After Ready only**, on that exact HEAD |

**Dedup before posting:** fetch live comments, reviews, and HEAD. Skip a
command when that exact `request_command` was already posted for the same
HEAD/round, or when that command already produced a usable result for that
HEAD. Ordinary `@coderabbitai review` does **not** satisfy the required
`@coderabbitai full review` before Ready: allow the first full-review
request on a HEAD after an ordinary review there. Never duplicate the same
command on the same HEAD unless the previous request explicitly failed and
policy allows **one** retry. Independent reviewers **must not independently post** these commands.

`SKIPPED`, `RATE_LIMITED`, `PENDING`, `SUMMARY_ONLY`, and `STALE` are
not clean reviews. Do not spam an unavailable bot; record the state and
follow fallback (next sequenced reviewer, human `APPROVED` on HEAD, or
escalation). Do not request Copilot before Ready. Do not fire CodeRabbit,
Amazon Q, and Sourcery on the same push.

If a fix creates a new HEAD, prior reviews and requests are stale.

## Inventory (every round, start and end)

Fetch live GitHub state:

- HEAD SHA, base, branch, draft flag, title, body;
- review submissions and requested reviewers;
- CodeRabbit **inline/thread** comments and reviews (Draft iterative
  findings); skip/status comments are `SKIPPED`, not a clean review;
- Copilot **inline/thread** comments (final-review code findings);
- Copilot overview text only to classify whether it is meta/footer-only
  (`Findings: None`) or points at open code findings;
- top-level issue/PR comments when they contain actionable code notes;
- check runs / statuses.

Use [`scripts/pr-gh-snapshot.sh`](../../../scripts/pr-gh-snapshot.sh) for a
deterministic baseline, then classify each item.

Deduplicate before acting on new bot output.

**Copilot overview vs code findings**

| Overview | Treat as |
|----------|----------|
| `Findings: None`, or only PR-body / attribution / process complaints | `NON_BLOCKING` — one short reject reply; do not edit the body |
| `Findings ≥ 1` or points at open inline findings | **BLOCKING code work** — investigate, fix or reject with evidence, **push**, reply, resolve after verify |
| Quota / unable to review | `RATE_LIMITED` — not a gate |

Agents must not skip open Copilot (or other) **code** threads. Leaving
them unresolved while claiming Ready/merge-ready is a policy violation.

Do not open fixup loops only to make an overview badge turn green.

## Four different concepts (do not conflate)

| Concept | Meaning |
|---------|---------|
| **Green check** | CI/policy/static-analysis status succeeded |
| **Review executed** | A reviewer bot or human submitted a review or explicit skip/rate-limit comment |
| **Substantive review** | The reviewer examined the diff on the recorded SHA and reported findings or explicit no-findings |
| **Approval** | GitHub review state `APPROVED` (may be routing-only) |

`success` on CodeRabbit, Sonar, or Snyk does **not** prove a code review ran.
Read the **comment body**, not only the status context.

## Review execution state (per source)

Separate from **finding** classification (`BLOCKING`, etc.). For each
reviewer integration, record:

| State | Meaning |
|-------|---------|
| `SUBSTANTIVE` | Review ran on the SHA; findings or inline threads to adjudicate |
| `NO_FINDINGS` | Review ran on the SHA; explicit clean substantive result |
| `SKIPPED` | Tool declined (e.g. star threshold, draft policy) — **not** a clean review |
| `RATE_LIMITED` | Quota exhausted — **not** a gate |
| `SUMMARY_ONLY` | Generated guide/context — **not** a code review |
| `STATIC_ANALYSIS` | Quality gate / scanner — track separately |
| `APPROVAL_ONLY` | `APPROVED` or comment without diff review (e.g. “checks only”) |
| `PENDING` | Requested or advertised but no outcome yet |
| `STALE` | Review or finding tied to an older commit than current HEAD |
| `MISSING` | No submission on this PR / HEAD when one is required |

[`scripts/pr-gh-snapshot.sh`](../../../scripts/pr-gh-snapshot.sh) (`.ps1`)
applies deterministic hints via `pr-classify-review-sources.*`. The
orchestrator must still read live review and issue-comment bodies when
classifying edge cases.

Record `execution_state` per source in `agent_space/pr-<n>/state.json`.

### HabiTV defaults (from real PR experience)

- **Amazon Q:** valuable in Draft rounds; treat as substantive when findings
  exist; becomes `STALE` when `commit_id ≠ HEAD`. Classifier `PENDING`
  requires `/q review` with `<!-- habitv-head:<40-char-sha> -->` matching
  current HEAD (or legacy `/q review <head-sha>`). Bare `/q review` is
  unknown association, not PENDING.
- **CodeRabbit:** Draft iterative reviewer (`.coderabbit.yaml`). Status
  green alone is not a clean review; often `SKIPPED` on this repo
  (&lt;10 stars). `APPROVED` is iterative only — never merge authorization.
- **Sourcery:** `SUMMARY_ONLY` / `RATE_LIMITED` — opportunistic, not a gate.
- **SonarCloud:** `STATIC_ANALYSIS` only.
- **Cursor Approval Agent:** `APPROVAL_ONLY` when it approves from checks
  without Bugbot/substantive diff review — **does not** satisfy final review.
- **Copilot:** preferred final substantive reviewer after Ready. Adjudicate
  inline findings on HEAD. A human `APPROVED` on HEAD also satisfies the
  final review gate when Copilot cannot review. Cursor Approval Agent alone
  does not. Overview badges alone never block merge. User authorization
  to mark Ready or merge remains a separate required step.

## PR body ownership

The orchestrator owns the canonical PR description (template sections).
Agents write template sections only and must not author tool footers.

Third-party tools (Sourcery, cubic, Cursor, etc.) may append description
blocks. Those appends are **tolerated**: not a CI failure, not a Ready
blocker, and not a reason to keep a Copilot overview as `BLOCKING` by
themselves. Reject such overview items with a short evidence reply citing
this policy. Advisory helper only:
[`scripts/validate-pr-public-body.sh`](../../../scripts/validate-pr-public-body.sh)
/ `.ps1` (always exit 0).

Optional: disable Sourcery **Enable pull request summary** in the dashboard
when convenient ([`docs/github-rulesets/README.md`](../../../docs/github-rulesets/README.md)).

## Copilot and merge (HabiTV model)

**Objective:** code is good and findings on the diff are handled so the
user can merge. Not: endless body/overview cleanup.

**Draft phase:** implementation, validation, CodeRabbit iterative review,
fix real code findings. Agents never merge, enable auto-merge, or approve
`merge-develop` before Ready.

**Final phase:**

```text
required CI green on HEAD
    ↓
actionable code threads adjudicated (fix or reject + resolve)
    ↓
@coderabbitai full review on HEAD (Draft iterative complete)
    ↓
/q review on that stabilized HEAD when Amazon Q is available
    ↓
user authorizes Ready
    ↓
one Copilot review on that Ready HEAD (findings handled), OR human APPROVED
    ↓
maintainer merge-develop environment approval on current HEAD
    ↓
maintainer squash merge (auto-merge stays off)
```

Quota / "unable to review" is not a blocker when CI is green and a human
approved on HEAD (or code threads are clean and the user authorizes).

Do not request Copilot before Ready or after every intermediate commit.
Do not block merge on overview-only "Changes recommended" with
`Findings: None`. CodeRabbit `APPROVED` is not merge authorization. A new
commit invalidates prior `merge-develop` environment approval.

## Live reconciliation (READY_GATE prerequisites)

On current HEAD, confirm:

- scope complete and validation recorded;
- full reactor validation when required ([`docs/development.md`](../../../docs/development.md));
- required GitHub checks pass;
- zero actionable unresolved **code** threads;
- Draft iterative review: `@coderabbitai full review` handled (or
  skip/quota treated as not a clean review with fallback);
- Amazon Q `/q review` on that stabilized HEAD when available;
- substantive signal on HEAD: Copilot findings adjudicated after Ready, or
  human `APPROVED` on HEAD (Cursor Approval Agent alone is insufficient);
- functional test: user **explicitly confirms success in the current
  conversation** when runtime behavior may change — else report
  `Functional validation: PENDING USER TEST`;
- explicit user authorization to mark Ready / merge;
- merge only after a successful `merge-develop` deployment on this HEAD.

```bash
scripts/pr-gh-snapshot.sh Mika3578/habitv <pr>
```

Local files alone are insufficient.

## Draft → Ready checklist (operational)

All items apply to **current PR HEAD** only:

1. Scope complete.
2. Focused tests pass when code changed.
3. Full reactor validation when applicable.
4. Required checks green on HEAD.
5. Actionable Copilot **code** threads inventoried and adjudicated.
   Overview-only / footer-only / `Findings: None` items: short reject,
   not a merge blocker.
6. Every `BLOCKING` **code** finding fixed or rejected with evidence.
7. Qualifying code threads have a disposition **reply** (what + why),
   then are resolved (`isResolved` verified). Never resolve without a
   reply.
8. No actionable unresolved code threads.
9. History cleaned when practical; title current. Third-party body
   footers ignored.
10. `@coderabbitai full review` posted by the orchestrator; result on
    HEAD handled (or skip/quota with documented fallback).
11. `/q review` posted after that stabilization when Amazon Q is
    available.
12. Substantive signal on HEAD after Ready: Copilot findings handled, or
    human `APPROVED` on HEAD.
13. User functional confirmation when applicable.
14. No newer commit invalidates the above.
15. Explicit authorization to mark Ready / merge.
16. Merge is a maintainer squash after a successful `merge-develop`
    deployment on this HEAD; CodeRabbit `APPROVED` is not merge
    authorization.

## Continuing an existing PR

1. INTAKE — write-capable (explicit action intent or ongoing work on the
   head) or read-only inventory.
2. SNAPSHOT — `REVIEW_HEAD`, `pr-gh-snapshot`, update `agent_space/pr-<n>/state.json`.
3. INVENTORY + ADJUDICATE — all sources; map duplicates.
4. If work remains: FIX_BATCH through RESOLVE; post the next sequenced
   Draft reviewer. Do not request Copilot in this step.
5. LIVE_RECONCILE + FINAL_REVIEW + READY_GATE.

## Deferred (not in every PR)

- **Merge queue:** future governance option for parallel provider PRs; requires
  `merge_group` workflow support — see
  [`docs/github-rulesets/README.md`](../../../docs/github-rulesets/README.md).

## Forbidden without conversation authorization

Merge, enabling auto-merge, approving `merge-develop`, marking Ready
before READY_GATE, unrelated GitHub mutations, destructive branch ops,
force-push outside approved workflow.
