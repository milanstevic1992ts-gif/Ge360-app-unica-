#!/usr/bin/env bash
set -euo pipefail

activity="feature/centrocantiere/src/main/java/it/edilmilan/ge360/centrocantiere/JobsiteCostAnalyticsActivity.kt"
chart="feature/centrocantiere/src/main/java/it/edilmilan/ge360/centrocantiere/CostDonutView.kt"
# Le statistiche si aprono dalla pagina «Soldi» della scheda cantiere.
hub="app/src/main/java/it/edilmilan/ge360/JobsiteMoneyPage.kt"
manifest="feature/centrocantiere/src/main/AndroidManifest.xml"
materials="feature/attrezzi/src/main/java/it/edilmilan/ge360/attrezzi/MaterialsActivity.kt"
main="app/src/main/java/it/edilmilan/ge360/MainActivity.kt"
safehome="app/src/main/java/it/edilmilan/ge360/SafeHomeFragment.kt"
gradle="app/build.gradle.kts"

for f in "$activity" "$chart" "$hub" "$manifest" "$materials"; do
  test -s "$f" || { echo "File statistiche cantiere mancante: $f" >&2; exit 1; }
done

grep -Fq 'class CostDonutView' "$chart"
grep -Fq 'data class DonutSlice' "$chart"
grep -Fq 'drawArc' "$chart"

grep -Fq 'title = "Costi / statistiche"' "$activity"
grep -Fq 'RIPARTIZIONE COSTI' "$activity"
grep -Fq 'MANODOPERA PER OPERATORE' "$activity"
grep -Fq 'MATERIALI CONSUMATI' "$activity"
grep -Fq 'MARGINE' "$activity"
grep -Fq 'FinanceStore(this)' "$activity"
grep -Fq 'DailyStore(context).use' "$activity"
grep -Fq 'MaterialInventoryStore(this)' "$activity"
grep -Fq 'max(materialFinanceCents, stockMaterialCents)' "$activity"
grep -Fq 'personnelPaymentsExcluded' "$activity"
grep -Fq 'EXTERNAL_ROLE_PREFIX' "$activity"

grep -Fq 'unitCost = stock.avgUnitCost' "$materials"
grep -Fq 'defaultType == MaterialStockMovement.TYPE_CONSUME' "$materials"

grep -Fq 'Costi e statistiche' "$hub"
grep -Fq 'JobsiteCostAnalyticsActivity::class.java' "$hub"
grep -Fq 'android:name=".JobsiteCostAnalyticsActivity"' "$manifest"
# These modules require at least their original compatible app version, not a frozen release number.
version_code=$(sed -nE 's/^[[:space:]]*versionCode = ([0-9]+)[[:space:]]*$/\1/p' "$gradle")
version_name=$(sed -nE 's/^[[:space:]]*versionName = "([0-9]+\.[0-9]+\.[0-9]+)"[[:space:]]*$/\1/p' "$gradle")
if ! [[ "$version_code" =~ ^[0-9]+$ && "$version_code" -ge 2126 && "$version_name" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "Versione GE360 non valida o inferiore alla compatibilità minima" >&2
  exit 1
fi
IFS=. read -r major minor patch <<< "$version_name"
if ! (( 10#$major > 0 || 10#$minor > 21 || (10#$minor == 21 && 10#$patch >= 25) )); then
  echo "versionName precedente a 0.21.25" >&2
  exit 1
fi

if grep -Fq 'SQLiteOpenHelper' "$activity" || grep -Fq 'JobsiteCostAnalyticsActivity' "$main" || grep -Fq 'JobsiteCostAnalyticsActivity' "$safehome"; then
  echo "Le statistiche cantiere non devono introdurre DB o bootstrap iniziale" >&2
  exit 1
fi

echo "Statistiche costi cantiere: contratto OK"
