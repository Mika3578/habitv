#!/usr/bin/env bash
# Classify review execution state (bash).
# Args: head_sha reviews_json_or_file comments_json_or_file [head_committed_at]
#        --self-test
# Prints JSON object. Used by pr-gh-snapshot.sh.
# CodeRabbit APPROVED is iterative only; it never sets final_review_gate_eligible.
# Amazon Q PENDING requires HEAD evidence: <!-- habitv-head:<40-sha> -->
# (or legacy "/q review <40-sha>"). Bare "/q review" stays unknown.

set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
HEAD_FIXTURE="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"

run_self_test() {
  local td="$ROOT/scripts/testdata/pr-classify-review-sources"
  local out
  if ! command -v jq >/dev/null 2>&1; then
    echo "pr-classify-review-sources: jq required for --self-test" >&2
    exit 1
  fi
  expect() {
    local name="$1"
    local reviews="$2"
    local comments="$3"
    local jqprog="$4"
    out="$(bash "$ROOT/scripts/pr-classify-review-sources.sh" "$HEAD_FIXTURE" "$reviews" "$comments")"
    if ! jq -e "$jqprog" >/dev/null <<<"$out"; then
      echo "pr-classify-review-sources: self-test failed: $name" >&2
      echo "$out" >&2
      exit 1
    fi
  }
  expect skip "$td/reviews-empty.json" "$td/comments-skip.json" \
    'any(.review_sources[]; .source=="coderabbit" and .execution_state=="SKIPPED")'
  expect rate "$td/reviews-empty.json" "$td/comments-rate-limited.json" \
    'any(.review_sources[]; .source=="coderabbit" and .execution_state=="RATE_LIMITED")'
  expect cr_approved "$td/reviews-coderabbit-approved.json" "$td/comments-empty.json" \
    '.iterative_review_on_head==true and .final_review_gate_eligible==false'
  expect copilot "$td/reviews-copilot-commented.json" "$td/comments-empty.json" \
    '.final_review_gate_eligible==true'
  expect aq_stale "$td/reviews-amazon-q-stale.json" "$td/comments-empty.json" \
    'any(.review_sources[]; .source=="amazon-q" and .execution_state=="STALE")'
  expect triggers "$td/reviews-empty.json" "$td/comments-triggers.json" \
    '((.reviewer_requests | map(.request_command) | index("@coderabbitai full review")) != null)
     and ((.reviewer_requests | map(.request_command) | index("/q review")) != null)
     and ((.reviewer_requests | map(.request_command) | index("@sourcery-ai review")) == null)
     and any(.reviewer_requests[]; .reviewer=="amazon-q" and .head_sha=="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa" and .created_at=="2026-10-06T09:05:00Z")
     and any(.review_sources[]; .source=="coderabbit" and .execution_state=="PENDING")
     and any(.review_sources[]; .source=="amazon-q" and .execution_state=="PENDING")'
  expect aq_stale_request "$td/reviews-empty.json" "$td/comments-amazon-q-stale-request.json" \
    '((.reviewer_requests | map(.reviewer) | index("amazon-q")) != null)
     and (all(.review_sources[]; .source != "amazon-q"))'
  expect aq_race_request "$td/reviews-empty.json" "$td/comments-amazon-q-race-request.json" \
    '((.reviewer_requests | map(select(.reviewer=="amazon-q" and ((.head_sha // "") == ""))) | length) > 0)
     and (all(.review_sources[]; .source != "amazon-q"))'
  echo "pr-classify-review-sources: self-test OK"
}

if [[ "${1:-}" == "--self-test" ]]; then
  run_self_test
  exit 0
fi

head_sha="${1:-}"
reviews_arg="${2:-[]}"
comments_arg="${3:-[]}"
head_committed_at="${4:-}"

if [[ -z "$head_sha" ]] || ! command -v jq >/dev/null 2>&1; then
  echo '{"review_sources":[],"reviewer_requests":[],"substantive_review_on_head":false,"final_review_gate_eligible":false,"iterative_review_on_head":false}'
  exit 0
fi

if [[ -f "$reviews_arg" ]]; then
  reviews_json="$(cat "$reviews_arg")"
else
  reviews_json="$reviews_arg"
fi
if [[ -f "$comments_arg" ]]; then
  comments_json="$(cat "$comments_arg")"
else
  comments_json="$comments_arg"
fi

jq -n \
  --arg head "$head_sha" \
  --arg head_at "$head_committed_at" \
  --argjson reviews "$reviews_json" \
  --argjson comments "$comments_json" \
  '
  def matchp($text; $pat): ($text // "") | index($pat) != null;
  def body_has($text; $pats):
    reduce $pats[] as $p (false; . or matchp($text; $p));
  def trim:
    ( . // "" ) | gsub("\r"; "") | gsub("^[[:space:]]+|[[:space:]]+$"; "");
  def is_copilot_login($login):
    ($login // "") | ascii_downcase | . == "copilot-pull-request-reviewer[bot]"
      or . == "github-copilot[bot]";
  def is_amazon_q_login($login):
    ($login // "") | ascii_downcase | . == "amazon-q-developer[bot]"
      or . == "amazon-q[bot]";
  def is_cursor_login($login):
    ($login // "") | ascii_downcase | . == "cursor[bot]";
  def is_coderabbit_login($login):
    ($login // "") | ascii_downcase | . == "coderabbitai[bot]";
  def is_sourcery_login($login):
    ($login // "") | ascii_downcase | . == "sourcery-ai[bot]";
  def is_sonar_login($login):
    ($login // "") | ascii_downcase | . == "sonarqubecloud[bot]"
      or . == "sonarcloud[bot]";

  def cr_skip_pats: [
    "does not receive automatic reviews",
    "fewer than 10 stars",
    "Review skipped",
    "Bot user detected",
    "Draft PRs are not automatically reviewed",
    "Draft PR not reviewed"
  ];
  def cr_rate_pats: ["Review rate limited"];

  ($reviews | map(select(is_copilot_login(.author.login)))) as $copilot |
  ($reviews | map(select(is_amazon_q_login(.author.login)))) as $aq |
  ($reviews | map(select(is_cursor_login(.author.login)))) as $cursor |
  ($reviews | map(select(is_coderabbit_login(.author.login)))) as $cr_r |
  ($comments | map(select(is_coderabbit_login(.user.login)))) as $cr_c |
  ($comments | map(select(is_sourcery_login(.user.login)))) as $so_c |
  ($comments | map(select(is_sonar_login(.user.login)))) as $sonar_c |
  ($reviews | map(select(
      (.state == "APPROVED")
      and (.commit.oid == $head)
      and (((.author.login // "") | test("\\[bot\\]$")) | not)
    ))) as $human_approved |
  def request_ts:
    if (.created_at // "") != "" then .created_at
    elif (.updated_at // "") != "" then .updated_at
    else "" end;
  ($comments | map(
      ((.body | trim) as $t |
      (request_ts) as $ts |
      if $t == "@coderabbitai full review" then
        {reviewer:"coderabbit",request_command:"@coderabbitai full review"}
        + (if $ts != "" then {created_at:$ts} else {} end)
        + (if (.id != null) then {comment_id:(.id|tostring)} else {} end)
      elif $t == "@coderabbitai review" then
        {reviewer:"coderabbit",request_command:"@coderabbitai review"}
        + (if $ts != "" then {created_at:$ts} else {} end)
        + (if (.id != null) then {comment_id:(.id|tostring)} else {} end)
      elif (
          ($t | capture("(?is)<!--\\s*habitv-head:(?<msha>[0-9a-fA-F]{40})\\s*-->") // {}) as $marker |
          ($t | gsub("(?s)<!--.*?-->"; "") | gsub("^[[:space:]]+|[[:space:]]+$"; "")) as $cmd |
          ($cmd == "/q review" or ($cmd | test("^/q review( [0-9a-fA-F]{40})?$")))
        ) then
        (
          ($t | capture("(?is)<!--\\s*habitv-head:(?<msha>[0-9a-fA-F]{40})\\s*-->") // {}) as $marker |
          ($t | gsub("(?s)<!--.*?-->"; "") | gsub("^[[:space:]]+|[[:space:]]+$"; "")) as $cmd |
          (
            if $cmd == "/q review" then
              {reviewer:"amazon-q",request_command:"/q review"}
              + (if (($marker.msha // "") != "") then {head_sha:($marker.msha | ascii_downcase)} else {} end)
            else
              (($cmd | capture("^/q review(?: (?<sha>[0-9a-fA-F]{40}))?$")) as $m |
                {reviewer:"amazon-q",request_command:"/q review"}
                + (if (($m.sha // "") != "") then {head_sha:($m.sha | ascii_downcase)}
                   elif (($marker.msha // "") != "") then {head_sha:($marker.msha | ascii_downcase)}
                   else {} end))
            end
          )
          + (if $ts != "" then {created_at:$ts} else {} end)
          + (if (.id != null) then {comment_id:(.id|tostring)} else {} end)
        )
      elif $t == "@sourcery-ai review" then
        {reviewer:"sourcery",request_command:"@sourcery-ai review"}
        + (if $ts != "" then {created_at:$ts} else {} end)
        + (if (.id != null) then {comment_id:(.id|tostring)} else {} end)
      else empty end)
    ) | group_by([.reviewer, .request_command, (.head_sha // "")]) | map(.[-1])) as $reqs |

  ([]) as $src |
  ($src
    + if ($copilot | length) == 0 then [{source:"copilot",execution_state:"MISSING",commit:""}]
      elif (($copilot | map(select(.commit.oid == $head)) | length) == 0)
      then [{source:"copilot",execution_state:"STALE",commit:$copilot[-1].commit.oid}]
      else
        (($copilot | map(select(.commit.oid == $head))[-1]) as $r |
          [{source:"copilot",
            execution_state:(if $r.state == "APPROVED" then "NO_FINDINGS" else "SUBSTANTIVE" end),
            commit:$r.commit.oid,
            github_state:$r.state}])
      end
    + if ($aq | length) > 0 then
        (($aq[-1]) as $r |
          [{source:"amazon-q",
            execution_state:(if $r.commit.oid != $head then "STALE"
              elif $r.state == "APPROVED" then "NO_FINDINGS"
              else "SUBSTANTIVE" end),
            commit:$r.commit.oid,
            github_state:$r.state}])
      elif ($reqs | any(.reviewer == "amazon-q" and (.head_sha // "") == $head)) then
        [{source:"amazon-q",execution_state:"PENDING"}]
      else [] end
    + ($cursor | map({
        source:"cursor",
        execution_state:(if .commit.oid != $head then "STALE" else "APPROVAL_ONLY" end),
        commit:.commit.oid,
        github_state:.state
      }))
    + (
        (($cr_r | map(select(.commit.oid == $head))) as $cr_head |
         ($cr_c[-1].body // "") as $cr_last_comment |
         if ($cr_head | length) > 0 then
           (($cr_head[-1]) as $r |
            if body_has(($r.body // ""); cr_rate_pats) then
              [{source:"coderabbit",execution_state:"RATE_LIMITED",commit:$r.commit.oid}]
            elif body_has(($r.body // ""); cr_skip_pats) then
              [{source:"coderabbit",execution_state:"SKIPPED",commit:$r.commit.oid}]
            elif $r.state == "APPROVED" then
              [{source:"coderabbit",execution_state:"NO_FINDINGS",commit:$r.commit.oid,github_state:$r.state}]
            else
              [{source:"coderabbit",execution_state:"SUBSTANTIVE",commit:$r.commit.oid,github_state:$r.state}]
            end)
         elif ($cr_c | length) > 0 and body_has($cr_last_comment; cr_rate_pats) then
           [{source:"coderabbit",execution_state:"RATE_LIMITED"}]
         elif ($cr_c | length) > 0 and body_has($cr_last_comment; cr_skip_pats) then
           [{source:"coderabbit",execution_state:"SKIPPED"}]
         elif ($cr_r | length) > 0 then
           [{source:"coderabbit",execution_state:"STALE",commit:$cr_r[-1].commit.oid}]
         elif ($cr_c | length) > 0 or ($reqs | any(.reviewer == "coderabbit")) then
           [{source:"coderabbit",execution_state:"PENDING"}]
         else [] end)
      )
    + if ($so_c | length) > 0 then
        (($so_c[-1].body) as $so_body |
          [{source:"sourcery",execution_state:(if body_has($so_body; ["diff characters","quota","6 days","6 hours"]) then "RATE_LIMITED"
            elif body_has($so_body; ["Reviewer'\''s Guide","review_guide"]) then "SUMMARY_ONLY"
            else "PENDING" end)}])
      elif ($reqs | any(.reviewer == "sourcery")) then
        [{source:"sourcery",execution_state:"PENDING"}]
      else [] end
    + if ($sonar_c | length) > 0 then [{source:"sonarcloud",execution_state:"STATIC_ANALYSIS"}] else [] end
  ) as $sources |

  {
    review_sources: $sources,
    reviewer_requests: $reqs,
    substantive_review_on_head: (
      ($sources | any((.execution_state == "SUBSTANTIVE" or .execution_state == "NO_FINDINGS") and .commit == $head))
      or (($human_approved | length) > 0)
    ),
    final_review_gate_eligible: (
      ($sources | any(.source == "copilot" and (.execution_state == "SUBSTANTIVE" or .execution_state == "NO_FINDINGS") and .commit == $head))
      or (($human_approved | length) > 0)
    ),
    iterative_review_on_head: (
      ($sources | any(.source == "coderabbit" and (.execution_state == "SUBSTANTIVE" or .execution_state == "NO_FINDINGS") and .commit == $head))
    )
  }
  '
