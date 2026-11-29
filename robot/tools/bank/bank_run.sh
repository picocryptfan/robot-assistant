#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-only
# bank_run.sh [--make-baseline] [--nightly BRANCH]: the phrase bank on the real model (docs/plans/test-depth.md §3, §7),
# from a worktree's robot/ on the PC. The Beelink does the work: BankModelTest writes the prompts (beelink-gradle),
# desk_bank.py asks llama-server there (started and stopped by it), BankModelTest scores the replies against the last
# release's verdicts made in the same form (b4: tools declared as the phone does), /home/user/Robot/logs/bank-nightly/
# baseline-tools.tsv on both machines (b3's text-call baseline.tsv is kept for rc4's gate). Prints the counts and the rows
# that newly fail, one line each; exits 0 only when the gate passes (nothing that passed at the baseline fails, every row
# answered). Exits 69 with one line, bank-model: NOT RUN: <why>, and no rows when the model couldn't be asked
# (desk_bank.py: llama-server, its loader or the model missing, no row answered, or another bank run holding its lock
# for an hour); a run with some rows answered and some not is a gate FAIL (1). Results by commit in logs/bank-nightly/ here: <commit>-verdicts.tsv, <commit>-replies.tsv, nightly.txt.
#   --make-baseline   write the baseline from this commit (the release's tag) instead of comparing with it.
#   --nightly BRANCH  only in /home/user/Robot/wt-bank-nightly: move it to origin/BRANCH first, then a normal run
#                     (cron, from 02:00 Atlantic: 0 6 * * * UTC; the run waits by itself for memory or a release build).
set -o pipefail
host=robot-build
L=${BANK_LOGS:-/home/user/Robot/logs/bank-nightly}  # BANK_LOGS, BANK_GRADLE: for test_bank.py's stubs
G=${BANK_GRADLE:-/home/user/Robot/harness/bin/beelink-gradle}
make=false nightly=
while [ $# -gt 0 ]; do case $1 in --make-baseline) make=true ;; --nightly) nightly=$2; shift ;; *) echo "usage: bank_run.sh [--make-baseline] [--nightly BRANCH]"; exit 2 ;; esac; shift; done
here=$(pwd -P); wt=${here%/robot}
[ "$here" = "$wt/robot" ] && [ -f "$here/tools/bank/desk_bank.py" ] || { echo "run it from a worktree's robot/"; exit 2; }
if [ -n "$nightly" ]; then
  [ "$wt" = /home/user/Robot/wt-bank-nightly ] || { echo "--nightly runs only in /home/user/Robot/wt-bank-nightly"; exit 2; }
  git fetch -q origin && git checkout -q --detach "origin/$nightly" || exit 2
fi
commit=$(git rev-parse --short=9 HEAD)
mkdir -p "$L"
base=$L/baseline-tools.tsv
log=$L/$commit-gradle.log
bs() { ssh -o BatchMode=yes -o ConnectTimeout=20 "$host" "$1" < /dev/null; }
gradle() {  # beelink-gradle, waiting while it's busy (75), at most an hour
  local i e; for i in $(seq 1 15); do "$G" "$@" >> "$log" 2>&1 < /dev/null; e=$?; [ $e -ne 75 ] && return $e; sleep 240; done
  echo "bank-model: the Beelink stayed busy for an hour: gave up"; return 75; }
props=$wt/robot/core/build/bank-model/run.properties
bs "mkdir -p $L; rm -f $props" || { echo "bank-model: the Beelink can't be reached"; exit 76; }
: > "$log"
gradle :core:testReleaseUnitTest --tests 'app.heyrobot.core.bank.BankModelTest' || { echo "bank-model: writing the prompts failed (gradle exit $?, $log)"; exit 1; }
out=$(bs "python3 $wt/robot/tools/bank/desk_bank.py $wt/robot/core/build/bank-model/prompts.jsonl $L/$commit-replies.tsv")
d=$?
if [ $d -eq 69 ]; then
  why=$(printf '%s\n' "$out" | sed -n 's/^desk_bank: NOT RUN: //p' | tail -1)
  echo "bank-model: NOT RUN: ${why:-desk_bank.py gave no reason}"; exit 69
fi
[ -z "$out" ] || printf '%s\n' "$out"
[ $d -eq 0 ] || [ $d -eq 3 ] || { echo "bank-model: desk_bank.py failed (exit $d)"; exit 1; }
$make || [ ! -f "$base" ] || rsync -a -e "ssh -o BatchMode=yes" "$base" "$host:$L/" < /dev/null
bs "printf 'replies=%s\nbaseline=%s\ncommit=%s\nmake-baseline=%s\n' $L/$commit-replies.tsv $base $commit $make > $props"
gradle :core:testReleaseUnitTest --rerun --tests 'app.heyrobot.core.bank.BankModelTest.score'; e=$?
bs "rm -f $props"
s=$here/core/build/test-results/bank-model
[ -f "$s/summary.txt" ] || { echo "bank-model: no summary (gradle exit $e, $log)"; exit 1; }
cat "$s/summary.txt"
cp "$s/verdicts.tsv" "$L/$commit-verdicts.tsv"
rsync -a -e "ssh -o BatchMode=yes" "$host:$L/$commit-replies.tsv" "$L/" < /dev/null
$make && { rsync -a -e "ssh -o BatchMode=yes" "$host:$base" "$base" < /dev/null || exit 1; }
echo "$(date -u +%FT%TZ) $commit $(tail -1 "$s/summary.txt")" >> "$L/nightly.txt"
exit $e
