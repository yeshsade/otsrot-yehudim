cd /home/claude/otsrot-yehudim/android-reader-claude/android; . /home/claude/env.sh
for i in $(seq 1 8); do ./gradlew --no-daemon -q --max-workers=2 -Pkotlin.compiler.execution.strategy=in-process "$@" > /home/claude/build1.log 2>&1 && { echo OK; exit 0; }; grep -q "429\|Could not resolve\|Could not GET\|timed out" /home/claude/build1.log || break; sleep 40; done
grep -v "^w:\|_OPTIONS" /home/claude/build1.log | grep "^e:\|error:\|FAILED\|AssertionError\|What went\|>" | head -40 | cut -c1-400; exit 1
