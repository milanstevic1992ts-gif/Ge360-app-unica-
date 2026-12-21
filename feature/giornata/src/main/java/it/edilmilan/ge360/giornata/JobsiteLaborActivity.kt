package it.edilmilan.ge360.giornata

import androidx.appcompat.app.AlertDialog
import android.content.Intent
import androidx.core.widget.doAfterTextChanged
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.CalendarView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.JobsiteContextPolicy
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.applyGe360Card
import it.edilmilan.ge360.core.common.ui.buildScreenHeaderWithSubtitle
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geActionBar
import it.edilmilan.ge360.core.common.ui.geStatRow
import it.edilmilan.ge360.core.common.ui.applyGe360Input
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class JobsiteLaborActivity : AppCompatActivity() {
    private lateinit var dailyStore: DailyStore
    private lateinit var jobsiteStore: JobsiteStore
    private lateinit var jobsite: JobsiteRecord
    private var people: List<PersonnelRecord> = emptyList()
    private var selectedDate: LocalDate = LocalDate.now()

    private lateinit var personnelSpinner: Spinner
    private lateinit var calendarView: CalendarView
    private lateinit var rateInput: EditText
    private lateinit var hoursInput: EditText
    private lateinit var noteInput: EditText
    private lateinit var preview: TextView
    private lateinit var dayTotal: TextView
    private lateinit var saveButton: MaterialButton
    private lateinit var scroller: ScrollView
    private lateinit var dateLabel: TextView
    private lateinit var summaryBox: LinearLayout
    private lateinit var historyBox: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dailyStore = DailyStore(this)
        jobsiteStore = JobsiteStore(this)
        dailyStore.ensurePersonnelCatalog()
        jobsite = resolveJobsite() ?: run {
            Toast.makeText(this, "Cantiere non trovato", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        people = dailyStore.personnel(activeOnly = true)
        setContentView(buildScreen())
        refreshPersonRate()
        refreshSummaryAndHistory()
    }

    override fun onResume() {
        super.onResume()
        if (::summaryBox.isInitialized) refreshSummaryAndHistory()
    }

    override fun onDestroy() {
        dailyStore.close()
        jobsiteStore.close()
        super.onDestroy()
    }

    private fun buildScreen(): View {
        val root = geScreen()
        root.addView(buildScreenHeaderWithSubtitle(
            context = this,
            title = "Presenze e costi",
            subtitle = "${jobsite.code} · ${jobsite.displayTitle()}",
            onBack = { finish() }
        ))

        val scroll = ScrollView(this).apply { clipToPadding = false }
        scroller = scroll
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(20))
        }
        scroll.addView(body)

        dayTotal = TextView(this).apply {
            textSize = 18f
            setTextColor(Ge360Brand.OnInverse)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(16), dp(15), dp(16), dp(15))
        }
        body.addView(MaterialCardView(this).apply {
            applyGe360Card(fill = Ge360Brand.Inverse, stroke = Ge360Brand.Inverse, radiusDp = 16)
            addView(dayTotal)
        }, full(-2))
        body.addView(sectionTitle("CHI HA LAVORATO?", "Scegli il dipendente e indica il tempo in cantiere."))
        if (people.isEmpty()) {
            body.addView(infoCard("Nessun operatore", "Aggiungi prima un collaboratore nel reparto Collaboratori."))
        }

        personnelSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@JobsiteLaborActivity,
                android.R.layout.simple_spinner_dropdown_item,
                people.map { "${it.name}${if (it.role.isBlank()) "" else " · ${it.role}"}" }.ifEmpty { listOf("Nessun operatore") }
            )
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    refreshPersonRate()
                }
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            }
        }
        body.addView(personnelSpinner, full(dp(54)))

        calendarView = CalendarView(this).apply {
            visibility = View.GONE
            firstDayOfWeek = java.util.Calendar.MONDAY
            maxDate = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() - 1
            minDate = LocalDate.of(2020, 1, 1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            date = selectedDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            setOnDateChangeListener { _, year, month, dayOfMonth ->
                selectedDate = LocalDate.of(year, month + 1, dayOfMonth)
                visibility = View.GONE
                dateLabel.text = selectedDate.format(DATE_FORMAT)
                loadExistingForSelectedDay()
            }
        }
        body.addView(calendarView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })

        dateLabel = TextView(this).apply {
            text = selectedDate.format(DATE_FORMAT)
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Ge360Brand.ForestDark)
            setPadding(dp(4), dp(8), dp(4), dp(6))
        }
        body.addView(geActionBar(
            geSecondaryButton("Oggi") {
                selectedDate = LocalDate.now()
                calendarView.visibility = View.GONE
                calendarView.date = selectedDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                dateLabel.text = selectedDate.format(DATE_FORMAT)
                loadExistingForSelectedDay()
            },
            geSecondaryButton("Cambia data") {
                calendarView.visibility = if (calendarView.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        ))
        body.addView(dateLabel)

        rateInput = numberField("Costo giornata €")
        hoursInput = numberField("Ore lavorate").apply { setText("8") }
        body.addView(geActionBar(
            geSecondaryButton("Mezza · 4 h") { hoursInput.setText("4") },
            geSecondaryButton("Intera · 8 h") { hoursInput.setText("8") }
        ))
        body.addView(geStatRow(labeledField("Costo per 8 h (€)", rateInput), labeledField("Ore effettive", hoursInput)))
        preview = TextView(this).apply {
            textSize = 18f
            setTextColor(Ge360Brand.ForestDark)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(6), dp(12), dp(6), dp(12))
        }
        body.addView(MaterialCardView(this).apply {
            applyGe360Card(fill = Ge360Brand.ForestSoft, stroke = Ge360Brand.ForestSoft, radiusDp = 14)
            addView(preview)
        }, full(-2))
        hoursInput.doAfterTextChanged { updatePreview() }
        rateInput.doAfterTextChanged { updatePreview() }

        noteInput = EditText(this).apply {
            applyGe360Input()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            hint = "Nota facoltativa"
            minLines = 1
            maxLines = 4
            gravity = Gravity.TOP
        }
        body.addView(noteInput, full(-2))

        saveButton = gePrimaryButton("Salva presenza") { saveSelectedDay() }.apply {
            isEnabled = people.isNotEmpty()
        }
        body.addView(saveButton)

        body.addView(geSecondaryButton("TIMER ORE REALI / RAPPORTINO") { openDailyTimer() })
        body.addView(geSecondaryButton("Personale e compensi del cantiere") {
            startActivity(Intent(this, CompensationActivity::class.java)
                .putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, jobsite.ge360Id))
        })
        summaryBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(summaryBox)
        body.addView(sectionTitle("STORICO CANTIERE", "Tocca una riga per modificarla. Tieni premuto per eliminarla."))
        historyBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(historyBox)

        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun updatePreview() {
        val hours = parseNumber(hoursInput.text.toString())
        val rate = parseNumber(rateInput.text.toString())
        preview.text = when {
            !rate.isFinite() || rate <= 0 -> "Inserisci il costo di una giornata"
            hours !in 0.25..24.0 -> "Inserisci da 0,25 a 24 ore"
            else -> "Costo presenza  ·  " + money(Math.round(hours * 60) * rate / 480.0)
        }
    }

    private fun refreshDayTotal() {
        val rows = dailyStore.sessionsForJobsite(jobsite.ge360Id).filter { it.workDate == selectedDate.toString() }
        val prefix = if (selectedDate == LocalDate.now()) "Oggi" else selectedDate.format(DATE_FORMAT)
        dayTotal.text = "$prefix  ·  ${formatMinutes(rows.sumOf { it.durationMinutes() })}  ·  ${money(rows.sumOf { it.laborCost() })}"
    }

    private fun refreshPersonRate() {
        val person = selectedPerson() ?: return
        if (!::saveButton.isInitialized) return
        val existing = dailyStore.laborDayEntry(person, jobsite.ge360Id, selectedDate)
        saveButton.text = if (existing == null) "Salva presenza" else "Aggiorna presenza"
        rateInput.setText(decimal(existing?.dailyRateSnapshot() ?: dailyStore.defaultDailyRateFor(person)))
        if (::hoursInput.isInitialized) hoursInput.setText(decimal(existing?.durationMinutes()?.toDouble()?.div(60.0) ?: 8.0))
        if (::noteInput.isInitialized) noteInput.setText(existing?.laborDayUserNote().orEmpty())
    }

    private fun loadExistingForSelectedDay() {
        refreshDayTotal()
        refreshPersonRate()
    }

    private fun saveSelectedDay() {
        val person = selectedPerson() ?: return toast("Aggiungi prima un operatore")
        val dailyRate = parseNumber(rateInput.text.toString())
        val hours = parseNumber(hoursInput.text.toString())
        if (!dailyRate.isFinite() || dailyRate <= 0.0) {
            rateInput.error = "Inserisci il costo giornaliero"
            return
        }
        if (!hours.isFinite() || hours < 0.25 || hours > 24.0) {
            hoursInput.error = "Ore non valide"
            return
        }
        val saved = runCatching {
            dailyStore.saveLaborDayEntry(
                jobsite = jobsite,
                personnel = person,
                workDate = selectedDate,
                hours = hours,
                dailyRate = dailyRate,
                userNote = noteInput.text.toString()
            )
        }.getOrElse { error ->
            toast(error.message ?: "Impossibile registrare la giornata")
            return
        }
        saveButton.text = "Aggiorna presenza"
        toast("${saved.collaborator} · ${selectedDate.format(DATE_FORMAT)} · ${money(saved.laborCost())}")
        refreshSummaryAndHistory()
    }

    private fun refreshSummaryAndHistory() {
        if (!::summaryBox.isInitialized || !::historyBox.isInitialized) return
        refreshDayTotal()
        val rows = dailyStore.laborDayEntriesForJobsite(jobsite.ge360Id)
        val calendarHours = rows.sumOf { it.durationMinutes() }.toDouble() / 60.0
        val equivalentDays = calendarHours / 8.0
        val calendarCost = rows.sumOf { it.laborCost() }
        val totalLaborCost = dailyStore.laborCostForJobsite(jobsite.ge360Id)
        val totalMinutes = dailyStore.totalMinutesForJobsite(jobsite.ge360Id)

        summaryBox.removeAllViews()
        summaryBox.addView(MaterialCardView(this).apply {
            applyGe360Card(fill = Ge360Brand.SurfaceWarm, stroke = Ge360Brand.BorderStrong, radiusDp = 18)
            setContentPadding(dp(14), dp(13), dp(14), dp(13))
            addView(LinearLayout(this@JobsiteLaborActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@JobsiteLaborActivity).apply {
                    text = "MANODOPERA CANTIERE"
                    textSize = 12f
                    letterSpacing = 0.06f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Ge360Brand.PrimaryDark)
                })
                addView(metricRow(
                    "ORE TOTALI", formatMinutes(totalMinutes),
                    "GG CALEND.", decimal(equivalentDays),
                    "COSTO TOTALE", money(totalLaborCost)
                ))
                if (rows.isNotEmpty()) addView(TextView(this@JobsiteLaborActivity).apply {
                    text = "Da calendario: ${decimal(calendarHours)} h · ${money(calendarCost)}"
                    textSize = 12f
                    setTextColor(Ge360Brand.TextSecondary)
                    setPadding(0, dp(7), 0, 0)
                })
                dailyStore.laborBreakdownForJobsite(jobsite.ge360Id).forEach { item ->
                    addView(TextView(this@JobsiteLaborActivity).apply {
                        text = "${item.collaborator} · ${formatMinutes(item.minutes)} · ${money(item.cost)}"
                        textSize = 12f
                        setTextColor(Ge360Brand.TextSecondary)
                        setPadding(0, dp(4), 0, 0)
                    })
                }
            })
        })

        historyBox.removeAllViews()
        if (rows.isEmpty()) {
            historyBox.addView(infoCard("Nessuna presenza manuale", "Scegli operatore e data dal calendario, poi registra la presenza."))
            return
        }
        rows.forEach { row ->
            historyBox.addView(MaterialCardView(this).apply {
                applyGe360Card(fill = Ge360Brand.Surface, stroke = Ge360Brand.Border, radiusDp = 15)
                setContentPadding(dp(13), dp(11), dp(13), dp(11))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(7) }
                isClickable = true
                isFocusable = true
                setOnClickListener { loadEntry(row) }
                setOnLongClickListener {
                    AlertDialog.Builder(this@JobsiteLaborActivity)
                        .setTitle("Eliminare la giornata?")
                        .setMessage("${row.collaborator} · ${formatDate(row.workDate)} · ${money(row.laborCost())}")
                        .setPositiveButton("Elimina") { _, _ ->
                            dailyStore.deleteLaborDayEntry(row.id)
                            refreshSummaryAndHistory()
                        }
                        .setNegativeButton("Annulla", null)
                        .show()
                    true
                }
                addView(LinearLayout(this@JobsiteLaborActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(this@JobsiteLaborActivity).apply {
                        text = "${formatDate(row.workDate)} · ${row.collaborator}"
                        textSize = 14.5f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(Ge360Brand.ForestDark)
                    })
                    addView(TextView(this@JobsiteLaborActivity).apply {
                        text = "${decimal(row.durationMinutes().toDouble() / 60.0)} h · ${money(row.laborCost())} · tariffa ${money(row.dailyRateSnapshot())}/giorno"
                        textSize = 12f
                        setTextColor(Ge360Brand.PrimaryDark)
                        setPadding(0, dp(3), 0, 0)
                    })
                    row.laborDayUserNote().takeIf { it.isNotBlank() }?.let { cleanNote ->
                        addView(TextView(this@JobsiteLaborActivity).apply {
                            text = cleanNote
                            textSize = 12f
                            setTextColor(Ge360Brand.TextSecondary)
                            setPadding(0, dp(3), 0, 0)
                        })
                    }
                })
            })
        }
    }

    private fun loadEntry(row: WorkSession) {
        selectedDate = runCatching { LocalDate.parse(row.workDate) }.getOrDefault(LocalDate.now())
        val index = people.indexOfFirst { it.ge360Id == row.personnelId || it.name.equals(row.collaborator, ignoreCase = true) }
        if (index < 0) return toast("Operatore non attivo")
        saveButton.text = "Aggiorna presenza"
        personnelSpinner.setSelection(index)
        refreshDayTotal()
        scroller.smoothScrollTo(0, 0)
        rateInput.setText(decimal(row.dailyRateSnapshot()))
        hoursInput.setText(decimal(row.durationMinutes().toDouble() / 60.0))
        noteInput.setText(row.laborDayUserNote())
        dateLabel.text = selectedDate.format(DATE_FORMAT)
        calendarView.date = selectedDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    private fun openDailyTimer() {
        startActivity(Intent(this, DailyWorkActivity::class.java).apply {
            putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, jobsite.ge360Id)
            putExtra(Ge360Contracts.EXTRA_JOBSITE_LOCAL_ID, jobsite.id)
            putExtra(Ge360Contracts.EXTRA_JOBSITE_CODE, jobsite.code)
        })
    }

    private fun selectedPerson(): PersonnelRecord? = people.getOrNull(personnelSpinner.selectedItemPosition)

    private fun resolveJobsite(): JobsiteRecord? {
        val uuid = intent.getStringExtra(Ge360Contracts.EXTRA_JOBSITE_ID).orEmpty()
        val localId = intent.getLongExtra(Ge360Contracts.EXTRA_JOBSITE_LOCAL_ID, 0L)
        return JobsiteContextPolicy.resolve(uuid, localId, jobsiteStore::getByGe360Id, jobsiteStore::get)
    }

    private fun infoCard(title: String, text: String): View = MaterialCardView(this).apply {
        applyGe360Card(fill = Ge360Brand.SurfaceWarm, stroke = Ge360Brand.Border, radiusDp = 16)
        setContentPadding(dp(13), dp(11), dp(13), dp(11))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
        addView(LinearLayout(this@JobsiteLaborActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@JobsiteLaborActivity).apply {
                this.text = title
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Ge360Brand.ForestDark)
            })
            addView(TextView(this@JobsiteLaborActivity).apply {
                this.text = text
                textSize = 12f
                setTextColor(Ge360Brand.TextSecondary)
                setPadding(0, dp(3), 0, 0)
            })
        })
    }

    private fun sectionTitle(title: String, subtitle: String): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(3), dp(18), dp(3), dp(8))
        addView(TextView(this@JobsiteLaborActivity).apply {
            text = title
            textSize = 12f
            letterSpacing = 0.06f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Ge360Brand.PrimaryDark)
        })
        addView(TextView(this@JobsiteLaborActivity).apply {
            text = subtitle
            textSize = 12f
            setTextColor(Ge360Brand.TextSecondary)
            setPadding(0, dp(2), 0, 0)
        })
    }

    private fun numberField(hintText: String) = EditText(this).apply {
        applyGe360Input()
        hint = hintText
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
    }

    private fun labeledField(label: String, field: EditText): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(TextView(this@JobsiteLaborActivity).apply {
            text = label
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Ge360Brand.TextSecondary)
            setPadding(dp(3), dp(5), dp(3), dp(2))
        })
        addView(field, full(-2))
    }

    private fun metricRow(l1: String, v1: String, l2: String, v2: String, l3: String, v3: String): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, dp(10), 0, 0)
        addView(metric(l1, v1), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(metric(l2, v2), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(metric(l3, v3), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun metric(label: String, value: String): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(TextView(this@JobsiteLaborActivity).apply {
            text = label
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Ge360Brand.TextSecondary)
        })
        addView(TextView(this@JobsiteLaborActivity).apply {
            text = value
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Ge360Brand.ForestDark)
            setPadding(0, dp(2), 0, 0)
        })
    }

    private fun full(height: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height)
    private fun parseNumber(value: String): Double = value.trim().replace(',', '.').toDoubleOrNull() ?: 0.0
    private fun decimal(value: Double): String = if (kotlin.math.abs(value - value.toInt()) < 0.0001) value.toInt().toString() else String.format(Locale.ITALY, "%.2f", value)
    private fun money(value: Double): String = NumberFormat.getCurrencyInstance(Locale.ITALY).format(value)
    private fun formatMinutes(minutes: Long): String {
        val h = minutes / 60
        val m = minutes % 60
        return if (m == 0L) "$h h" else "$h h ${m}m"
    }
    private fun formatDate(value: String): String = runCatching { LocalDate.parse(value).format(DATE_FORMAT) }.getOrDefault(value)
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ITALY)
    }
}
