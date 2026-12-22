#!/usr/bin/env bash
set -euo pipefail

# Guardia del design system GE360 (restyling Fase 0).
#
# Le schermate gia' migrate non devono tornare indietro: niente misure scritte
# a mano (dp(16), dp(104)...), niente colori esadecimali e niente form dentro i
# popup centrati. Le misure arrivano da GeSpace / GeTouch / GeRadius, i colori
# da Ge360Brand, i form da geBottomSheet.
#
# L'elenco MIGRATED puo' solo allungarsi: quando una schermata e' sistemata, si
# aggiunge qui e da quel momento resta protetta.

ROOT="$(cd "$(dirname "$0")/.." && pwd)"

MIGRATED="
feature/planimetrie/src/main/java/it/edilmilan/ge360/planimetrie/Plan3D.kt
feature/planimetrie/src/main/java/it/edilmilan/ge360/planimetrie/OutdoorRooms.kt
feature/planimetrie/src/main/java/it/edilmilan/ge360/planimetrie/FloorPlan3DActivity.kt
feature/preventivi/src/main/java/it/edilmilan/ge360/preventivi/MultiWorkCart.kt
feature/preventivi/src/main/java/it/edilmilan/ge360/preventivi/BathroomTemplate.kt
feature/preventivi/src/main/java/it/edilmilan/ge360/preventivi/BathroomConfigurator.kt
feature/preventivi/src/main/java/it/edilmilan/ge360/preventivi/SurfaceWorkRules.kt
feature/preventivi/src/main/java/it/edilmilan/ge360/preventivi/TerraceTemplate.kt
feature/preventivi/src/main/java/it/edilmilan/ge360/preventivi/TerraceConfigurator.kt
feature/preventivi/src/main/java/it/edilmilan/ge360/preventivi/WorkDescriptions.kt
core/common/src/main/java/it/edilmilan/ge360/core/common/ui/GePageBlocks.kt
core/common/src/main/java/it/edilmilan/ge360/core/common/ui/GeSignature.kt
app/src/main/java/it/edilmilan/ge360/SiteDayPlanner.kt
app/src/test/java/it/edilmilan/ge360/SiteDayPlannerTest.kt
app/src/main/java/it/edilmilan/ge360/SiteDayStore.kt
app/src/main/java/it/edilmilan/ge360/SiteDayUi.kt
app/src/main/java/it/edilmilan/ge360/SiteLoadActivity.kt
app/src/main/java/it/edilmilan/ge360/SiteDayPhaseActivity.kt
app/src/main/java/it/edilmilan/ge360/SiteLoadReminders.kt
app/src/main/java/it/edilmilan/ge360/DossierExport.kt
app/src/main/java/it/edilmilan/ge360/ClientFolderActivity.kt
app/src/main/java/it/edilmilan/ge360/JobsiteClosingActivity.kt
app/src/main/java/it/edilmilan/ge360/CloseActions.kt
app/src/main/java/it/edilmilan/ge360/ClosingData.kt
app/src/test/java/it/edilmilan/ge360/JobsiteClosingTest.kt
app/src/main/java/it/edilmilan/ge360/JobsiteClosing.kt
app/src/main/java/it/edilmilan/ge360/LiveSal.kt
feature/preventivi/src/main/java/it/edilmilan/ge360/preventivi/SiteExtra.kt
app/src/test/java/it/edilmilan/ge360/SiteExtraTest.kt
app/src/main/java/it/edilmilan/ge360/LiveExtra.kt
app/src/main/java/it/edilmilan/ge360/LiveImpression.kt
app/src/main/java/it/edilmilan/ge360/JobsiteMoneyPage.kt
app/src/main/java/it/edilmilan/ge360/JobsitePageKit.kt
app/src/main/java/it/edilmilan/ge360/JobsiteTodayPage.kt
app/src/main/java/it/edilmilan/ge360/JobsitePhasesPage.kt
app/src/main/java/it/edilmilan/ge360/JobsiteArchivePage.kt
app/src/main/java/it/edilmilan/ge360/JobsiteToday.kt
app/src/main/java/it/edilmilan/ge360/JobsiteDayStore.kt
app/src/main/java/it/edilmilan/ge360/CloseDayActivity.kt
app/src/main/java/it/edilmilan/ge360/CloseDayReminders.kt
app/src/main/java/it/edilmilan/ge360/NeedsText.kt
app/src/main/java/it/edilmilan/ge360/ClosuresActivity.kt
core/common/src/main/java/it/edilmilan/ge360/core/common/WorkCalendar.kt
app/src/test/java/it/edilmilan/ge360/JobsiteTodayTest.kt
feature/centrocantiere/src/main/java/it/edilmilan/ge360/centrocantiere/JobsiteHubActivity.kt
core/common/src/main/java/it/edilmilan/ge360/core/common/JobsiteFlow.kt
app/src/main/java/it/edilmilan/ge360/LiveJobsite.kt
feature/clienti/src/main/java/it/edilmilan/ge360/clienti/RelationshipRules.kt
app/src/test/java/it/edilmilan/ge360/JobsiteMoneyBoardTest.kt
app/src/main/java/it/edilmilan/ge360/JobsiteMoneyBoard.kt
core/common/src/main/java/it/edilmilan/ge360/core/common/ui/GeBlocks.kt
app/src/main/java/it/edilmilan/ge360/TodayFragment.kt
app/src/main/java/it/edilmilan/ge360/TodayList.kt
feature/spese/src/main/java/it/edilmilan/ge360/spese/ExpensesActivity.kt
feature/clienti/src/main/java/it/edilmilan/ge360/clienti/ClientJourneyUi.kt
feature/preventivi/src/main/java/it/edilmilan/ge360/preventivi/EstimateWhatsApp.kt
app/src/main/java/it/edilmilan/ge360/EstimateAcceptedActivity.kt
app/src/main/java/it/edilmilan/ge360/FollowUpStrategyActivity.kt
feature/clienti/src/main/java/it/edilmilan/ge360/clienti/ClientProfileSheet.kt
feature/clienti/src/main/java/it/edilmilan/ge360/clienti/ClientCheckInSheet.kt
core/common/src/main/java/it/edilmilan/ge360/core/common/ClientOutlook.kt
core/common/src/main/java/it/edilmilan/ge360/core/common/ui/GeCharts.kt
app/src/main/java/it/edilmilan/ge360/ClientOutlookReader.kt
app/src/main/java/it/edilmilan/ge360/ClientStoryActivity.kt
core/common/src/main/java/it/edilmilan/ge360/core/common/ClientCheckIn.kt
core/common/src/main/java/it/edilmilan/ge360/core/common/Greetings.kt
core/common/src/test/java/it/edilmilan/ge360/core/common/GreetingsTest.kt
core/common/src/main/java/it/edilmilan/ge360/core/common/GreetingSettingsStore.kt
app/src/main/java/it/edilmilan/ge360/GreetingsReader.kt
app/src/main/java/it/edilmilan/ge360/GreetingsTodayActivity.kt
app/src/test/java/it/edilmilan/ge360/TodayListTest.kt
app/src/main/java/it/edilmilan/ge360/GreetingReminders.kt
app/src/main/java/it/edilmilan/ge360/GreetingSettingsActivity.kt
feature/clienti/src/main/java/it/edilmilan/ge360/clienti/ClientGreetingsSection.kt
app/src/main/java/it/edilmilan/ge360/GreetingsAi.kt
app/src/main/java/it/edilmilan/ge360/FollowUpAi.kt
"

failures=0
for file in $MIGRATED; do
  path="$ROOT/$file"
  test -f "$path" || { echo "FALLITO: file migrato mancante: $file"; failures=$((failures + 1)); continue; }

  # dp(12), dp( 8 ) ... ma non dp(GeSpace.MD) ne' dp(GeSpace.SM + 2).
  if grep -nE '\bdp\( *[0-9]' "$path"; then
    echo "FALLITO: misure scritte a mano in $file (usa GeSpace, GeTouch o GeRadius)"
    failures=$((failures + 1))
  fi
  if grep -nE '"#[0-9A-Fa-f]{6,8}"|Color\.parseColor|Color\.rgb\(|Color\.WHITE|Color\.BLACK' "$path"; then
    echo "FALLITO: colori scritti a mano in $file (usa Ge360Brand)"
    failures=$((failures + 1))
  fi
  # Un popup con una vista dentro e' un form: va in geBottomSheet.
  if grep -nE '\.setView\(' "$path"; then
    echo "FALLITO: form dentro un popup in $file (usa geBottomSheet)"
    failures=$((failures + 1))
  fi
done

if [ "$failures" -gt 0 ]; then
  echo
  echo "Design system GE360: $failures controlli falliti"
  exit 1
fi
echo "GE360 design system guard: OK"
