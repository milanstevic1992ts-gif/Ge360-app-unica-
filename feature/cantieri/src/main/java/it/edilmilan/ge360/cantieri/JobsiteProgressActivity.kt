package it.edilmilan.ge360.cantieri

import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeSheetBuilder
import androidx.appcompat.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.card.MaterialCardView
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.time.temporal.ChronoUnit
import org.json.JSONArray
import java.util.Locale
import kotlin.math.roundToInt

class JobsiteProgressActivity : AppCompatActivity() {
    private lateinit var store: JobsiteStore
    private lateinit var job: JobsiteRecord
    private val currency = NumberFormat.getCurrencyInstance(Locale.ITALY)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ge360Brand.sync(this)
        store = JobsiteStore(applicationContext)
        val jobId = intent.getStringExtra(it.edilmilan.ge360.core.common.Ge360Contracts.EXTRA_JOBSITE_ID)
            .orEmpty().ifBlank { intent.getStringExtra(EXTRA_JOB_ID).orEmpty() }
        val found = store.getByGe360Id(jobId)
        if (found == null) {
            Toast.makeText(this, "Cantiere non trovato", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        job = found
        store.ensureProgressTemplate(job)
        render()
    }

    override fun onDestroy() {
        if (::store.isInitialized) store.close()
        super.onDestroy()
    }

    private fun render() {
        if (isFinishing) return
        setContentView(buildScreen())
    }

    private fun buildScreen(): View {
        val summary = store.progressSummary(job.ge360Id)
        val items = summary?.items.orEmpty()
        val milestones = store.milestones(job.ge360Id)

        val scroll = ScrollView(this).apply {
            setBackgroundColor((Ge360Brand.Background))
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(34))
        }
        scroll.addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        root.addView(header())
        root.addView(text(job.displayTitle(), 18f, Ge360Brand.Text, bold = true).apply { setPadding(0, dp(13), 0, 0) })
        root.addView(text(buildString {
            append(job.status)
            if (job.workType.isNotBlank()) append(" · ${job.workType}")
            if (job.code.isNotBlank()) append(" · ${job.code}")
        }, 12f, Ge360Brand.TextSecondary).apply { setPadding(0, dp(2), 0, 0) })

        root.addView(sectionTitle("Avanzamento reale", "Le fasi hanno un peso: GE360 calcola il completamento reale del cantiere.", 24))
        root.addView(progressSummaryCard(summary))
        root.addView(finishScenarioCard())
        root.addView(progressHistoryCard(summary))

        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(22), 0, dp(9))
            addView(text("Fasi lavoro", 21f, Ge360Brand.Text, bold = true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(actionText("+ Fase") { editPhase(null) })
        })

        items.forEachIndexed { index, item ->
            if (index > 0) root.addView(space(8))
            root.addView(phaseCard(item))
        }

        root.addView(sectionTitle("SAL e acconti", "Programmazione incassi. Un SAL non diventa cassa finché l'incasso non viene registrato in Spese.", 27))
        root.addView(actionCard("+ NUOVO SAL / ACCONTO", "Importo, scadenza e stato della richiesta") { editMilestone(null) })

        if (milestones.isEmpty()) {
            root.addView(space(9))
            root.addView(emptyCard("Nessun SAL pianificato. Le statistiche possono comunque suggerire un acconto in base all'avanzamento reale."))
        } else {
            milestones.forEach { row ->
                root.addView(space(8))
                root.addView(milestoneCard(row))
            }
        }

        root.addView(infoCard())
        return scroll
    }

    private fun header(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(TextView(this@JobsiteProgressActivity).apply {
            text = "‹"
            textSize = 34f
            setTextColor((Ge360Brand.Text))
            gravity = Gravity.CENTER
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(42), dp(46)))
        addView(LinearLayout(this@JobsiteProgressActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(text("Avanzamento & SAL", 27f, Ge360Brand.Text, bold = true))
            addView(text("GE360 · controllo cantiere", 11f, Ge360Brand.Accent, bold = true))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(TextView(this@JobsiteProgressActivity).apply {
            text = "↻"
            textSize = 21f
            gravity = Gravity.CENTER
            setTextColor((Ge360Brand.TextSecondary))
            background = rounded(Ge360Brand.Surface, 13f, Ge360Brand.Border)
            setOnClickListener { render() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
    }

    private fun progressSummaryCard(summary: JobsiteProgressSummary?): View {
        val percent = summary?.percent ?: 0
        val done = summary?.items?.count { it.progressPercent >= 100 } ?: 0
        val total = summary?.items?.size ?: 0
        return MaterialCardView(this).apply {
            radius = dp(19).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = (Ge360Brand.Inverse)
            setCardBackgroundColor((Ge360Brand.Inverse))
            addView(LinearLayout(this@JobsiteProgressActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(17), dp(16), dp(17), dp(17))
                addView(text("AVANZAMENTO CANTIERE", 10f, Ge360Brand.OnInverse, bold = true))
                addView(text("$percent%", 34f, Ge360Brand.OnInverse, bold = true).apply { setPadding(0, dp(4), 0, 0) })
                addView(progressBar(percent, Ge360Brand.Success, dark = true).apply { setPadding(0, dp(8), 0, 0) })
                addView(text("$done/$total fasi completate · pesi totali ${summary?.totalWeight ?: 0}", 11f, Ge360Brand.OnInverse).apply {
                    setPadding(0, dp(9), 0, 0)
                })
                addView(text("Usa questa percentuale come avanzamento fisico reale, non come percentuale di tempo trascorso.", 11f, Ge360Brand.OnInverse).apply {
                    setPadding(0, dp(5), 0, 0)
                })
            })
        }
    }

    /**
     * Measurements are recorded ONLY after the operator confirms.
     * Changing a percentage never silently generates historical dates.
     */
    /** Explicit scenario assumptions, no probabilistic claims or auto-updated deadlines. */
    private fun finishScenarioCard(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(sectionTitle(
            "Scenari di completamento",
            "Tre ipotesi dal ritmo storico reale, solo con misurazioni confrontabili",
            18
        ))
        val result = runCatching { store.progressForecast(job.ge360Id) }.getOrNull()
        addView(whiteCard().apply {
            addView(LinearLayout(this@JobsiteProgressActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(15), dp(14), dp(15), dp(14))
                if (result == null) {
                    addView(text(
                        "Simulazione non disponibile. Consulta lo storico e le fasi del cantiere.",
                        12f, Ge360Brand.Accent
                    ))
                } else {
                    addView(text(
                        result.quality, 14f, Ge360Brand.Text, bold = true
                    ))
                    if (!result.canShowDates) {
                        result.reasons.forEach { reason ->
                            addView(text(reason, 12f, Ge360Brand.Accent).apply {
                                setPadding(0, dp(8), 0, 0)
                            })
                        }
                        addView(text(
                            "Non vengono mostrate date senza evidenza sufficiente.",
                            11f, Ge360Brand.TextSecondary
                        ).apply { setPadding(0, dp(8), 0, 0) })
                    } else {
                        addView(text(
                            result.reasons.joinToString("\n"), 12f, Ge360Brand.TextSecondary
                        ).apply { setPadding(0, dp(7), 0, dp(11)) })
                        result.scenarios.forEach { scenario ->
                            val difference = result.targetEnd?.let { target ->
                                val days = ChronoUnit.DAYS.between(target, scenario.date)
                                when {
                                    days > 0 -> " · " + days + " gg oltre la fine prevista"
                                    days < 0 -> " · " + (-days) + " gg prima della fine prevista"
                                    else -> " · coincide con la fine prevista"
                                }
                            }.orEmpty()
                            addView(text(
                                scenario.label + " · " + scenario.date + difference,
                                13f, if (scenario.label.startsWith("Lento")) Ge360Brand.Accent else Ge360Brand.Text,
                                bold = true
                            ).apply { setPadding(0, dp(6), 0, dp(6)) })
                        }
                        addView(text(
                            "Scenari ipotetici dal ritmo osservato, non date di consegna garantite.",
                            11f, Ge360Brand.TextSecondary
                        ).apply { setPadding(0, dp(9), 0, 0) })
                    }
                    addView(actionText("IPOTESI E LIMITI  ⓘ") {
                        AlertDialog.Builder(this@JobsiteProgressActivity)
                            .setTitle("Come leggere gli scenari")
                            .setMessage(result.assumptions.joinToString("\n\n") +
                                "\n\nIl pannello Avanzamento non verifica da solo ordini, meteo e lavorazioni bloccate. " +
                                "Consulta anche i segnali della Settimana cantieri.")
                            .setPositiveButton("Chiudi", null)
                            .show()
                    })
                }
            })
        })
    }

    private fun progressHistoryCard(summary: JobsiteProgressSummary?): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(sectionTitle(
                "Storico avanzamento",
                "Misurazioni autentiche con data, pesi e dettaglio delle fasi. Non inventa il passato.",
                18
            ))
            addView(actionCard(
                "＋ REGISTRA RILEVAZIONE ORA",
                if (summary == null) "Prima configura le fasi del cantiere"
                else "Conferma il " + summary.percent + "% attuale; conserva data e fasi senza sovrascrivere il passato"
            ) {
                captureProgress()
            })
            val snapshots = runCatching { store.progressSnapshots(job.ge360Id, 12) }
                .getOrElse {
                    addView(text("Storico non leggibile; nessun dato è stato cancellato.", 12f, Ge360Brand.Accent))
                    emptyList()
                }
            if (snapshots.isEmpty()) {
                addView(emptyCard("Nessuna rilevazione registrata finora. Il valore attuale NON è uno storico."))
                return@apply
            }
            val trend = JobsiteProgressHistory.analyze(snapshots)
            addView(space(10))
            addView(whiteCard().apply {
                addView(LinearLayout(this@JobsiteProgressActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(14), dp(13), dp(14), dp(13))
                    addView(text(
                        snapshots.size.toString() + " rilevazioni recenti · " +
                            trend.observedDays + " giorni distinti",
                        13f, Ge360Brand.Text, bold = true
                    ))
                    if (trend.deltaPoints != null) {
                        val signed = if (trend.deltaPoints > 0) "+" else ""
                        addView(text(
                            "Variazione osservata: " + signed + trend.deltaPoints + " punti percentuali",
                            17f, if (trend.deltaPoints < 0) Ge360Brand.Accent else Ge360Brand.Success, bold = true
                        ))
                        addView(text(
                            "Tra " + trend.firstDate + " e " + trend.lastDate +
                                " · media osservata " +
                                String.format(Locale.ITALY, "%.2f", trend.pointsPerDay ?: 0.0) +
                                " punti/giorno (non una previsione)",
                            11f, Ge360Brand.TextSecondary
                        ))
                    }
                    addView(text(trend.explanation, 11f, Ge360Brand.TextSecondary))
                })
            })
            snapshots.take(8).forEachIndexed { i, entry ->
                if (i > 0) addView(space(6))
                val stamp = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ITALY)
                    .format(Date(entry.capturedAt))
                addView(whiteCard(clickable = true, action = { showSnapshotDetails(entry) }).apply {
                    addView(LinearLayout(this@JobsiteProgressActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(14), dp(11), dp(14), dp(11))
                        addView(text(
                            stamp + "  ·  " + entry.percent + "%",
                            15f, Ge360Brand.Text, bold = true
                        ))
                        addView(text(
                            entry.phaseCount.toString() + " fasi · peso " + entry.totalWeight +
                                " · stato rilevato: " + entry.jobsiteStatus,
                            11f, Ge360Brand.TextSecondary
                        ))
                        if (entry.targetEndDate.isNotBlank()) addView(text(
                            "Fine prevista alla rilevazione: " + entry.targetEndDate,
                            11f, Ge360Brand.TextSecondary
                        ))
                        if (entry.note.isNotBlank()) addView(text(entry.note, 12f, Ge360Brand.Text))
                    })
                })
            }
            if (snapshots.size > 8) addView(actionText("Mostra tutte le rilevazioni") {
                val all = runCatching { store.progressSnapshots(job.ge360Id, 2000) }
                    .getOrElse { return@actionText toast("Archivio delle rilevazioni non disponibile") }
                AlertDialog.Builder(this@JobsiteProgressActivity)
                    .setTitle("Archivio avanzamento · " + all.size + " rilevazioni recenti")
                    .setItems(all.map { item ->
                        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ITALY).format(Date(item.capturedAt)) +
                            " · " + item.percent + "%"
                    }.toTypedArray()) { _, position -> showSnapshotDetails(all[position]) }
                    .setNegativeButton("Chiudi", null)
                    .show()
            })
        }

    private fun showSnapshotDetails(entry: JobsiteProgressSnapshot) {
        val phaseDetails = runCatching {
            val array = JSONArray(entry.phasesJson)
            (0 until array.length()).joinToString("\n") { i ->
                val phase = array.getJSONObject(i)
                "• " + phase.optString("title", "Fase") + ": " +
                    phase.optInt("percent") + "% (peso " + phase.optInt("weight") + ")"
            }
        }.getOrElse { "Dettaglio fasi non leggibile: la rilevazione resta archiviata." }
        val captured = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ITALY)
            .format(Date(entry.capturedAt))
        AlertDialog.Builder(this)
            .setTitle("Rilevazione · " + entry.percent + "%")
            .setMessage(
                "Registrata: " + captured +
                    "\nData di lavoro: " + entry.observedDate +
                    "\nStato al momento: " + entry.jobsiteStatus +
                    "\nFine prevista al momento: " + entry.targetEndDate.ifBlank { "Non impostata" } +
                    "\n\nFASI AL MOMENTO DELLA RILEVAZIONE:\n" + phaseDetails +
                    (if (entry.note.isBlank()) "" else "\n\nNota: " + entry.note)
            )
            .setPositiveButton("Chiudi", null)
            .show()
    }

    private fun captureProgress() {
        if (store.progressSummary(job.ge360Id) == null) {
            toast("Prima crea e controlla almeno una fase")
            return
        }
        val note = EditText(this).apply {
            hint = "Nota per la rilevazione (facoltativa)"
            minLines = 2
        }
        GeSheetBuilder(this)
            .setTitle("Registrare lo stato di adesso?")
            .setMessage("GE360 salva la percentuale pesata, le fasi e l'orario reali. " +
                "La rilevazione sarà storica e non verrà sovrascritta dalle modifiche successive.")
            .setView(dialogBox(note))
            .setNegativeButton("Annulla", null)
            .setPositiveButton("Registra") { _, _ ->
                runCatching {
                    store.captureProgressSnapshot(job.ge360Id, note.text.toString())
                }.onSuccess { recorded ->
                    toast("Rilevazione " + recorded.percent + "% salvata con data attuale")
                    render()
                }.onFailure { error ->
                    toast(error.message ?: "Impossibile salvare la rilevazione")
                }
            }
            .show()
    }

    private fun phaseCard(item: JobsiteProgressItem): View = whiteCard().apply {
        addView(LinearLayout(this@JobsiteProgressActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15))
            addView(LinearLayout(this@JobsiteProgressActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(LinearLayout(this@JobsiteProgressActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(text(item.title, 15f, Ge360Brand.Text, bold = true))
                    addView(text("Peso ${item.weight}%", 10f, Ge360Brand.TextSecondary, bold = true))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(text("${item.progressPercent}%", 20f, if (item.progressPercent >= 100) Ge360Brand.Success else Ge360Brand.Accent, bold = true))
                addView(actionText("  ✎") { editPhase(item) })
            })
            addView(progressBar(item.progressPercent, if (item.progressPercent >= 100) Ge360Brand.Success else Ge360Brand.PrimaryDark).apply {
                setPadding(0, dp(9), 0, dp(7))
            })
            if (item.note.isNotBlank()) addView(text(item.note, 11f, Ge360Brand.TextSecondary).apply { setPadding(0, 0, 0, dp(7)) })
            addView(quickProgress(item))
        })
    }

    private fun quickProgress(item: JobsiteProgressItem): View = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(LinearLayout(this@JobsiteProgressActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            listOf(0, 25, 50, 75, 100).forEachIndexed { index, value ->
                if (index > 0) addView(spaceHorizontal(6))
                addView(TextView(this@JobsiteProgressActivity).apply {
                    text = "$value%"
                    textSize = 12f
                    setTypeface(typeface, Typeface.BOLD)
                    val selected = item.progressPercent == value
                    setTextColor((if (selected) Ge360Brand.OnInverse else Ge360Brand.TextSecondary))
                    background = rounded(if (selected) Ge360Brand.Inverse else Ge360Brand.Background, 12f, if (selected) Ge360Brand.Inverse else Ge360Brand.Border)
                    setPadding(dp(11), dp(7), dp(11), dp(7))
                    setOnClickListener {
                        store.setProgress(item.id, value)
                        render()
                    }
                })
            }
        })
    }

    private fun editPhase(existing: JobsiteProgressItem?) {
        val titleInput = EditText(this).apply {
            hint = "Nome fase"
            setText(existing?.title.orEmpty())
        }
        val weightInput = EditText(this).apply {
            hint = "Peso (es. 15)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText((existing?.weight ?: 10).toString())
        }
        val noteInput = EditText(this).apply {
            hint = "Nota facoltativa"
            setText(existing?.note.orEmpty())
        }
        val box = dialogBox(titleInput, weightInput, noteInput)
        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Nuova fase" else "Modifica fase")
            .setView(box)
            .setPositiveButton("Salva") { _, _ ->
                val name = titleInput.text.toString().trim()
                if (name.isBlank()) return@setPositiveButton toast("Inserisci il nome della fase")
                val rows = store.progressItems(job.ge360Id)
                store.saveProgressItem(
                    (existing ?: JobsiteProgressItem(jobsiteId = job.ge360Id, sortOrder = rows.size)).copy(
                        title = name,
                        phase = name,
                        weight = weightInput.text.toString().toIntOrNull()?.coerceIn(1, 100) ?: 10,
                        note = noteInput.text.toString().trim()
                    )
                )
                render()
            }
            .setNegativeButton("Annulla", null)
            .apply {
                if (existing != null) setNeutralButton("Elimina") { _, _ ->
                    store.deleteProgressItem(existing.id)
                    render()
                }
            }
            .show()
    }

    private fun milestoneCard(row: JobsiteMilestone): View {
        val style = when (row.status) {
            JobsiteMilestone.STATUS_TO_REQUEST -> Ge360Brand.Accent to Ge360Brand.PrimarySoft
            JobsiteMilestone.STATUS_REQUESTED -> Ge360Brand.TechnicalBlue to Ge360Brand.ForestSoft
            JobsiteMilestone.STATUS_CLOSED -> Ge360Brand.Success to Ge360Brand.SuccessSoft
            JobsiteMilestone.STATUS_CANCELLED -> Ge360Brand.TextSecondary to Ge360Brand.Background
            else -> Ge360Brand.TextSecondary to Ge360Brand.Background
        }
        return whiteCard().apply {
            addView(LinearLayout(this@JobsiteProgressActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(15))
                addView(LinearLayout(this@JobsiteProgressActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(LinearLayout(this@JobsiteProgressActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(text(row.title, 15f, Ge360Brand.Text, bold = true))
                        addView(text(if (row.dueDate.isBlank()) "Nessuna scadenza" else "Scadenza ${row.dueDate}", 10f, Ge360Brand.TextSecondary))
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(text(currency.format(row.amount), 18f, Ge360Brand.Text, bold = true))
                })
                addView(LinearLayout(this@JobsiteProgressActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(10), 0, 0)
                    addView(TextView(this@JobsiteProgressActivity).apply {
                        text = row.status.uppercase(Locale.ITALY)
                        textSize = 12f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor((style.first))
                        background = rounded(style.second, 9f)
                        setPadding(dp(8), dp(5), dp(8), dp(5))
                    })
                    addView(View(this@JobsiteProgressActivity), LinearLayout.LayoutParams(0, 1, 1f))
                    addView(actionText("Modifica") { editMilestone(row) })
                })
                if (row.note.isNotBlank()) addView(text(row.note, 11f, Ge360Brand.TextSecondary).apply { setPadding(0, dp(8), 0, 0) })
                addView(statusRow(row).apply { setPadding(0, dp(10), 0, 0) })
            })
        }
    }

    private fun statusRow(row: JobsiteMilestone): View = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(LinearLayout(this@JobsiteProgressActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            listOf(
                JobsiteMilestone.STATUS_PLANNED,
                JobsiteMilestone.STATUS_TO_REQUEST,
                JobsiteMilestone.STATUS_REQUESTED,
                JobsiteMilestone.STATUS_CLOSED
            ).forEachIndexed { index, status ->
                if (index > 0) addView(spaceHorizontal(6))
                addView(TextView(this@JobsiteProgressActivity).apply {
                    text = status
                    textSize = 12f
                    val selected = row.status == status
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor((if (selected) Ge360Brand.OnInverse else Ge360Brand.TextSecondary))
                    background = rounded(if (selected) Ge360Brand.Inverse else Ge360Brand.Background, 12f)
                    setPadding(dp(10), dp(7), dp(10), dp(7))
                    setOnClickListener { store.setMilestoneStatus(row.id, status); render() }
                })
            }
        })
    }

    private fun editMilestone(existing: JobsiteMilestone?) {
        val titleInput = EditText(this).apply { hint = "Titolo (es. SAL impianti)"; setText(existing?.title ?: "SAL / Acconto") }
        val amountInput = EditText(this).apply {
            hint = "Importo €"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(existing?.amount?.takeIf { it > 0 }?.toString().orEmpty())
        }
        val dueInput = EditText(this).apply { hint = "Scadenza YYYY-MM-DD"; setText(existing?.dueDate.orEmpty()) }
        val noteInput = EditText(this).apply { hint = "Nota facoltativa"; setText(existing?.note.orEmpty()) }
        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Nuovo SAL / Acconto" else "Modifica SAL / Acconto")
            .setView(dialogBox(titleInput, amountInput, dueInput, noteInput))
            .setPositiveButton("Salva") { _, _ ->
                val amount = amountInput.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0
                if (amount <= 0.0) return@setPositiveButton toast("Inserisci un importo valido")
                store.saveMilestone(
                    (existing ?: JobsiteMilestone(jobsiteId = job.ge360Id)).copy(
                        title = titleInput.text.toString().trim().ifBlank { "SAL / Acconto" },
                        amount = amount,
                        dueDate = dueInput.text.toString().trim(),
                        note = noteInput.text.toString().trim()
                    )
                )
                render()
            }
            .setNegativeButton("Annulla", null)
            .apply {
                if (existing != null) setNeutralButton("Elimina") { _, _ -> store.deleteMilestone(existing.id); render() }
            }
            .show()
    }

    private fun infoCard(): View = MaterialCardView(this).apply {
        radius = dp(15).toFloat()
        cardElevation = 0f
        strokeWidth = dp(1)
        strokeColor = (Ge360Brand.Border)
        setCardBackgroundColor((Ge360Brand.PrimarySoft))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(22) }
        addView(text(
            "Regola GE360: avanzamento = lavoro fisicamente eseguito. SAL = richiesta/pianificazione. Incassato = solo il movimento registrato nel modulo Spese. Tenere distinti questi tre dati rende affidabili forecast e cassa.",
            11f, Ge360Brand.Accent, bold = true
        ).apply { setPadding(dp(14), dp(12), dp(14), dp(12)) })
    }

    private fun sectionTitle(title: String, subtitle: String, top: Int): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(top), 0, dp(10))
        addView(text(title, 21f, Ge360Brand.Text, bold = true))
        addView(text(subtitle, 11f, Ge360Brand.TextSecondary).apply { setPadding(0, dp(2), 0, 0) })
    }

    private fun actionCard(title: String, subtitle: String, action: () -> Unit): View = whiteCard(clickable = true, action = action).apply {
        addView(LinearLayout(this@JobsiteProgressActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(15), dp(13), dp(13), dp(13))
            addView(LinearLayout(this@JobsiteProgressActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(title, 12f, Ge360Brand.Accent, bold = true))
                addView(text(subtitle, 11f, Ge360Brand.TextSecondary).apply { setPadding(0, dp(2), 0, 0) })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(text("→", 24f, Ge360Brand.Text, bold = true))
        })
    }

    private fun emptyCard(message: String): View = whiteCard().apply {
        addView(text(message, 12f, Ge360Brand.TextSecondary).apply { setPadding(dp(14), dp(12), dp(14), dp(12)) })
    }

    private fun whiteCard(clickable: Boolean = false, action: (() -> Unit)? = null): MaterialCardView = MaterialCardView(this).apply {
        radius = dp(16).toFloat()
        cardElevation = 0f
        strokeWidth = dp(1)
        strokeColor = (Ge360Brand.Border)
        setCardBackgroundColor(Ge360Brand.Surface)
        isClickable = clickable
        isFocusable = clickable
        if (action != null) setOnClickListener { action() }
    }

    private fun progressBar(percent: Int, color: Int, dark: Boolean = false): View {
        val value = percent.coerceIn(0, 100)
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val fill = value.coerceAtLeast(1)
            addView(View(this@JobsiteProgressActivity).apply { background = rounded(color, 4f) }, LinearLayout.LayoutParams(0, dp(7), fill.toFloat()))
            addView(View(this@JobsiteProgressActivity).apply { background = rounded(if (dark) Ge360Brand.Forest else Ge360Brand.Background, 4f) }, LinearLayout.LayoutParams(0, dp(7), (100 - fill).coerceAtLeast(0).toFloat()))
        }
    }

    private fun dialogBox(vararg views: View): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(4), dp(20), 0)
        views.forEach { addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(5) }) }
    }

    private fun actionText(label: String, action: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 12f
        setTextColor((Ge360Brand.Accent))
        setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(7), dp(6), dp(7), dp(6))
        setOnClickListener { action() }
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false): TextView = TextView(this).apply {
        text = value
        textSize = size
        setTextColor((color))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun rounded(fill: Int, radiusDp: Float, stroke: Int? = null): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radiusDp.toInt()).toFloat()
        setColor((fill))
        if (stroke != null) setStroke(dp(1), (stroke))
    }

    private fun space(height: Int): View = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(height)) }
    private fun spaceHorizontal(width: Int): View = View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(width), 1) }
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    companion object {
        const val EXTRA_JOB_ID = "jobsite_ge360_id"
    }
}
