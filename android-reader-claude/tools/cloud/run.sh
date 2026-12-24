. /home/claude/env.sh; P=com.yeshsade.otzarot.reader; O=/home/claude/otsrot-yehudim/android-reader-claude/android/reader/build/outputs/apk
inst(){ adb install -r -g $O/direct/debug/reader-direct-debug.apk | tail -1; adb install -r -g $O/androidTest/direct/debug/reader-direct-debug-androidTest.apk | tail -1; adb shell appops set $P MANAGE_EXTERNAL_STORAGE allow; }
probe(){ timeout 560 adb shell am instrument -w "$@" $P.test/$P.LeanProbe | grep -v "^INSTRUMENTATION_CODE\|^$" | cut -c1-600; }
pics(){ mkdir -p /home/claude/shots; for f in "$@"; do adb exec-out run-as $P cat files/$f > /home/claude/shots/$f; done; }
