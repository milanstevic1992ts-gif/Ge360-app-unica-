#!/usr/bin/env bash
set -euo pipefail

helper="feature/giornata/src/main/java/it/edilmilan/ge360/giornata/LaborDaySessions.kt"
activity="feature/giornata/src/main/java/it/edilmilan/ge360/giornata/JobsiteLaborActivity.kt"
daily="feature/giornata/src/main/java/it/edilmilan/ge360/giornata/DailyStore.kt"
manifest="feature/giornata/src/main/AndroidManifest.xml"
# Ore e squadra stanno nella pagina «Soldi»; il costo lo legge LiveJobsite.
hub="app/src/main/java/it/edilmilan/ge360/JobsiteMoneyPage.kt"
live="app/src/main/java/it/edilmilan/ge360/LiveJobsite.kt"
main="app/src/main/java/it/edilmilan/ge360/MainActivity.kt"
safehome="app/src/main/java/it/edilmilan/ge360/SafeHomeFragment.kt"

for file in "$helper" "$activity" "$daily" "$manifest" "$hub" "$live"; do
  test -s "$file" || { echo "File manodopera cantiere mancante: $file" >&2; exit 1; }
done

grep -Fq 'SLOBODAN_DEFAULT_DAILY_RATE = 92.0' "$helper"
grep -Fq 'fun DailyStore.saveLaborDayEntry' "$helper"
grep -Fq 'fun DailyStore.hasTimedSessionForDay' "$helper"
grep -Fq '!workDate.isAfter(LocalDate.now())' "$helper"
grep -Fq 'Superate 24 ore tra i cantieri' "$helper"
grep -Fq 'Giornata retroattiva' "$helper"
grep -Fq 'writableDatabase.insertOrThrow("work_sessions"' "$helper"
grep -Fq 'dailyRate / STANDARD_DAY_HOURS' "$helper"
grep -Fq 'fun WorkSession.dailyRateSnapshot' "$helper"

grep -Fq 'CalendarView' "$activity"
grep -Fq 'Salva presenza' "$activity"
grep -Fq 'TIMER ORE REALI / RAPPORTINO' "$activity"
grep -Fq 'Costo presenza' "$activity"
grep -Fq "Mezza · 4 h" "$activity"
grep -Fq "Intera · 8 h" "$activity"
grep -Fq "hasTimedSessionForDay(personnel" "$helper"
grep -Fq 'dailyStore.laborCostForJobsite' "$activity"

grep -Fq 'android:name=".JobsiteLaborActivity"' "$manifest"
grep -Fq 'Ore e squadra' "$hub"
grep -Fq 'JobsiteLaborActivity::class.java' "$hub"
grep -Fq 'data.labor' "$hub"
grep -Fq 'laborCostForJobsite' "$live"

# Le giornate retroattive usano work_sessions, già esportato/importato da Giornata.
grep -Fq 'root.put("sessions"' "$daily"
grep -Fq 'sessionRows = root.optJSONArray("sessions")' "$daily"

# Niente database parallelo e niente inizializzazione nel bootstrap sicuro.
if grep -Fq 'SQLiteOpenHelper' "$helper" || grep -Fq 'ge360_labor_days.db' "$helper"; then
  echo "La manodopera retroattiva deve riusare il database Giornata" >&2
  exit 1
fi
if grep -Fq 'JobsiteLaborActivity' "$main" || grep -Fq 'JobsiteLaborActivity' "$safehome"; then
  echo "Manodopera cantiere non deve entrare nel bootstrap principale" >&2
  exit 1
fi

echo "Manodopera cantiere: contratto OK"
