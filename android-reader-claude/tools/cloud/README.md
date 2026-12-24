# כלי בנייה ובדיקה בסביבת הענן

להעתיק ל־`/home/claude/` בתחילת שיחה חדשה.
- `env.sh` — משתני הסביבה. `g.sh <משימות gradle>` — בונה ומדפיס OK או שגיאות.
- `run.sh` — ‏`inst` מתקין, `probe -e mode <מצב> -e file <קובץ>` מריץ בדיקה, `pics <שמות>` מביא תמונות ל־`/home/claude/shots`.
- `mkbook.py days <קובץ יעד> <תאריך יום ראשון> <כותרת>` — חוברת בדיקה, עם הטורים במקומם האמיתי. צריך את המפה מתוך חוברת אמיתית (הקובץ המצורף `otzarot-progress-map.v1.json`) בשם `/home/claude/maps/855-days.json`.
- `sheet.py <יעד.jpg> <תמונות>` — כמה צילומים זה ליד זה.

באמולטור האיטי: `adb shell wm size 540x1140`, `adb shell wm density 220`, וביטול אנימציות החלונות. אחרי ההדלקה לחכות עד ש־`/sdcard/Download` קיים.
