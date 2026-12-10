package it.edilmilan.ge360

import android.content.Intent
import android.animation.ValueAnimator
import android.graphics.drawable.RippleDrawable
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import com.google.android.material.floatingactionbutton.FloatingActionButton
import it.edilmilan.ge360.backup.BackupScheduler
import it.edilmilan.ge360.backup.BackupActivity
import it.edilmilan.ge360.core.backup.RestoreRecoveryState
import it.edilmilan.ge360.backup.JobsiteReplicaCoordinator
import it.edilmilan.ge360.core.common.ui.BaseGeActivity
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeRadius
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.GeVisualPolicy
import it.edilmilan.ge360.core.common.ui.geFeedbackColor
import it.edilmilan.ge360.core.common.ui.brandRounded
import it.edilmilan.ge360.giornata.CollaboratorPaymentReminderScheduler
import it.edilmilan.ge360.home.HomeFragment
import it.edilmilan.ge360.storage.JobsitePersistenceCoordinator
import it.edilmilan.ge360.core.common.R as CommonR

class MainActivity : BaseGeActivity() {

    /** Una voce della barra in basso: icona sopra, etichetta sotto. */
    private class NavTab(val container: LinearLayout, val icon: ImageView, val label: TextView)

    private var currentDestination = R.id.nav_home
    private lateinit var navTabs: Map<Int, NavTab>
    private var servicesStarted = false
    private var directLaunchPending = false
    private val navigationHeightDp: Int get() = GeVisualPolicy.navigationHeight(resources.configuration.fontScale)

    override fun onCreate(savedInstanceState: Bundle?) {
        val recoveryPending = RestoreRecoveryState.hasPending(this)
        super.onCreate(if (recoveryPending) null else savedInstanceState)
        if (recoveryPending) {
            openRecovery()
            return
        }

        // Il guscio iniziale resta indipendente da XML complessi e database.
        val root = buildBootstrapShell()
        setContentView(root)

        currentDestination = savedInstanceState?.getInt(STATE_DESTINATION, R.id.nav_home)
            ?.takeIf(::isKnownDestination)
            ?: R.id.nav_home

        val restoredFragment = supportFragmentManager.findFragmentById(R.id.mainContainer)
        if (savedInstanceState == null || restoredFragment == null) {
            showDestination(currentDestination, force = true)
        }
        updateNavSelection(currentDestination)

        // I servizi non essenziali partono solo dopo che la prima UI è stata mostrata.
        root.postDelayed({ startNonCriticalServices() }, 1200L)
    }

    override fun onResume() {
        super.onResume()
        directLaunchPending = false
        if (!isFinishing && RestoreRecoveryState.hasPending(this)) openRecovery()
    }

    private fun openRecovery() {
        startActivity(Intent(this, BackupActivity::class.java))
        finish()
    }

    private fun buildBootstrapShell(): FrameLayout {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Ge360Brand.Background)
        }

        val content = FrameLayout(this).apply { id = R.id.mainContainer }
        root.addView(
            content,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ).apply { bottomMargin = dp(navigationHeightDp) }
        )

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(GeSpace.SM), dp(GeSpace.SM), dp(GeSpace.SM), dp(GeSpace.SM))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Ge360Brand.Surface)
                cornerRadii = floatArrayOf(
                    dp(GeRadius.PILL).toFloat(), dp(GeRadius.PILL).toFloat(),
                    dp(GeRadius.PILL).toFloat(), dp(GeRadius.PILL).toFloat(),
                    0f, 0f, 0f, 0f
                )
                setStroke(dp(1), Ge360Brand.Border)
            }
            elevation = dp(12).toFloat()
        }
        val scrollTabs = GeVisualPolicy.navigationNeedsScroll(resources.configuration.screenWidthDp,
            resources.configuration.fontScale, 5)
        val navHost = HorizontalScrollView(this).apply {
            isFillViewport = true
            isHorizontalScrollBarEnabled = scrollTabs
            isScrollbarFadingEnabled = false
            addView(bottomBar, FrameLayout.LayoutParams(
                if (scrollTabs) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT))
        }
        root.addView(navHost, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(navigationHeightDp)).apply { gravity = Gravity.BOTTOM })

        val tabs = linkedMapOf(
            R.id.nav_home to createNavTab("Oggi", R.drawable.ic_nav_home),
            R.id.nav_cantieri to createNavTab("Cantieri", R.drawable.ic_nav_jobsites),
            R.id.nav_preventivi to createNavTab("Preventivi", R.drawable.ic_nav_estimates),
            R.id.nav_rilievi to createNavTab("Rilievi", R.drawable.ic_nav_floorplans),
            R.id.nav_altro to createNavTab("Altro", R.drawable.ic_nav_more)
        )

        tabs.forEach { (destination, tab) ->
            bottomBar.addView(
                tab.container,
                LinearLayout.LayoutParams(
                    if (scrollTabs) dp(GeVisualPolicy.navigationTabWidth(resources.configuration.fontScale)) else 0,
                    ViewGroup.LayoutParams.MATCH_PARENT, if (scrollTabs) 0f else 1f).apply {
                    marginStart = dp(2)
                    marginEnd = dp(2)
                }
            )
            tab.container.setOnClickListener {
                onNavigationTap(destination)
            }
        }
        navTabs = tabs

        val quickAdd = FloatingActionButton(this).apply {
            setImageResource(CommonR.drawable.ic_ge360_add)
            contentDescription = "Aggiungi rapidamente"
            backgroundTintList = android.content.res.ColorStateList.valueOf(Ge360Brand.PrimaryDark)
            imageTintList = android.content.res.ColorStateList.valueOf(Ge360Brand.OnPrimary)
            setOnClickListener { showQuickAdd() }
        }
        root.addView(
            quickAdd,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                marginEnd = dp(GeSpace.LG)
                bottomMargin = dp(navigationHeightDp + GeSpace.MD)
            }
        )

        // Su telefoni a gesti la barra finiva sotto la maniglia di sistema:
        // qui le lasciamo lo spazio che il sistema dichiara.
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            navHost.updateLayoutParams<FrameLayout.LayoutParams> { height = dp(navigationHeightDp) + bottom }
            bottomBar.setPadding(
                dp(GeSpace.SM),
                dp(GeSpace.SM),
                dp(GeSpace.SM),
                dp(GeSpace.SM) + bottom
            )
            content.updateLayoutParams<FrameLayout.LayoutParams> { bottomMargin = dp(navigationHeightDp) + bottom }
            quickAdd.updateLayoutParams<FrameLayout.LayoutParams> {
                bottomMargin = dp(navigationHeightDp + GeSpace.MD) + bottom
            }
            insets
        }

        return root
    }

    private fun createNavTab(label: String, iconRes: Int): NavTab {
        val icon = ImageView(this).apply {
            setImageResource(iconRes)
            setColorFilter(Ge360Brand.TextSecondary)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
        }
        val text = TextView(this).apply {
            this.text = label
            textSize = GeType.CAPTION
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            includeFontPadding = true
            setTextColor(Ge360Brand.TextSecondary)
            gravity = Gravity.CENTER
            setPadding(0, dp(GeSpace.XS), 0, 0)
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = label
            setPadding(dp(2), dp(GeSpace.XS), dp(2), dp(GeSpace.XS))
            addView(icon)
            addView(text)
        }
        return NavTab(container, icon, text)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(STATE_DESTINATION, currentDestination)
        super.onSaveInstanceState(outState)
    }

    /** Direct module launches are user events only, never replayed by saved-state restore. */
    private fun onNavigationTap(itemId: Int) {
        val route = SmartNavigation.tabRoute(itemId)
        if (route != null) {
            launchOperational(route)
        } else {
            showDestination(itemId, force = itemId == currentDestination, userInitiated = true)
        }
    }

    private fun launchOperational(route: SmartNavigation.Route) =
        launchNavigationIntent(SmartNavigation.intent(this, route))

    fun showUniversalSearch() {
        if (isFinishing || isDestroyed || directLaunchPending) return
        if (RestoreRecoveryState.hasPending(this)) { openRecovery(); return }
        UniversalSearchDialog(this, ::launchNavigationIntent).show()
    }

    private fun launchNavigationIntent(target: Intent) {
        if (directLaunchPending || isFinishing || isDestroyed) return
        if (RestoreRecoveryState.hasPending(this)) {
            openRecovery()
            return
        }
        directLaunchPending = true
        runCatching { startActivity(target) }
            .onFailure { error ->
                directLaunchPending = false
                Log.e("GE360_NAV", "Errore apertura modulo", error)
                Toast.makeText(this, "Modulo non disponibile. Riprova.", Toast.LENGTH_LONG).show()
            }
    }

    /** Legacy overview remains explicitly reachable from Altro, never a mandatory stop. */
    fun openSectionOverview(section: String) {
        val destination = when (section) {
            MainSectionFragment.SECTION_JOBSITES -> R.id.nav_cantieri
            MainSectionFragment.SECTION_ESTIMATES -> R.id.nav_preventivi
            MainSectionFragment.SECTION_FLOORPLANS -> R.id.nav_rilievi
            else -> return
        }
        showDestination(destination, force = true)
    }

    private fun showDestination(itemId: Int, force: Boolean = false, userInitiated: Boolean = false) {
        if (!isKnownDestination(itemId)) return
        if (!force && itemId == currentDestination && supportFragmentManager.findFragmentById(R.id.mainContainer) != null) {
            updateNavSelection(itemId)
            return
        }

        val fragment = when (itemId) {
            R.id.nav_cantieri -> MainSectionFragment.newInstance(MainSectionFragment.SECTION_JOBSITES)
            R.id.nav_preventivi -> MainSectionFragment.newInstance(MainSectionFragment.SECTION_ESTIMATES)
            R.id.nav_rilievi -> MainSectionFragment.newInstance(MainSectionFragment.SECTION_FLOORPLANS)
            R.id.nav_altro -> MainSectionFragment.newInstance(MainSectionFragment.SECTION_MORE)
            // "Oggi" e' la schermata iniziale: come SafeHomeFragment non apre
            // database prima del primo frame, ma invece di elencare moduli
            // mostra la giornata e le quattro azioni quotidiane.
            else -> TodayFragment()
        }

        runCatching {
            if (supportFragmentManager.isStateSaved) return@runCatching false
            supportFragmentManager.beginTransaction().apply {
                if (GeVisualPolicy.animateNavigation(userInitiated && itemId != currentDestination,
                        ValueAnimator.areAnimatorsEnabled())) {
                    setCustomAnimations(R.anim.ge360_enter, 0)
                }
                replace(R.id.mainContainer, fragment)
            }.commitNow()
            true
        }.onSuccess { committed ->
            if (committed) {
                currentDestination = itemId
                updateNavSelection(itemId)
            }
        }.onFailure { error ->
            Log.e("GE360_NAV", "Errore apertura destinazione $itemId", error)
            // Se e' la schermata iniziale a non aprirsi, si ripiega sulla Home
            // di bootstrap invece di mostrare un errore: l'app deve sempre
            // partire. Per tutto il resto resta la schermata di recupero.
            if (itemId == R.id.nav_home && showBootstrapHome()) {
                currentDestination = itemId
                updateNavSelection(itemId)
            } else {
                showNavigationRecovery(error)
            }
        }
    }

    /** Ultima rete di sicurezza all'avvio: Home leggera, nessun dato letto. */
    private fun showBootstrapHome(): Boolean = runCatching {
        if (supportFragmentManager.isStateSaved) return@runCatching false
        supportFragmentManager.beginTransaction()
            .replace(R.id.mainContainer, SafeHomeFragment())
            .commitNow()
        true
    }.onFailure { Log.e("GE360_NAV", "Home di bootstrap non disponibile", it) }
        .getOrDefault(false)

    fun openFullDashboard() {
        runCatching {
            supportFragmentManager.beginTransaction()
                .replace(R.id.mainContainer, HomeFragment())
                .commitNow()
        }.onFailure { error ->
            Log.e("GE360_HOME", "Dashboard completa non caricabile", error)
            showNavigationRecovery(error)
        }
    }

    private fun updateNavSelection(itemId: Int) {
        if (!::navTabs.isInitialized) return
        navTabs.forEach { (destination, tab) ->
            val selected = destination == itemId
            val tint = if (selected) Ge360Brand.Accent else Ge360Brand.TextSecondary

            tab.container.isSelected = selected
            if (selected) tab.container.post {
                tab.container.requestRectangleOnScreen(android.graphics.Rect(0, 0,
                    tab.container.width, tab.container.height), true)
            }
            tab.icon.setColorFilter(tint)
            tab.label.setTextColor(tint)
            tab.label.setTypeface(tab.label.typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
            val fill = if (selected) Ge360Brand.PrimarySoft else Ge360Brand.Surface
            tab.container.background = RippleDrawable(
                geFeedbackColor(tint),
                brandRounded(fill = fill, strokeDp = 0, radiusDp = GeRadius.CARD),
                brandRounded(fill = Ge360Brand.Surface, strokeDp = 0, radiusDp = GeRadius.CARD)
            )
        }
    }

    private fun showNavigationRecovery(error: Throwable) {
        val container = findViewById<FrameLayout>(R.id.mainContainer) ?: return
        container.removeAllViews()
        container.addView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(28), dp(28), dp(28), dp(28))
                setBackgroundColor(Ge360Brand.Background)

                addView(TextView(this@MainActivity).apply {
                    text = "GE360 è avviato"
                    textSize = 24f
                    setTextColor(Ge360Brand.ForestDark)
                    gravity = Gravity.CENTER
                    setTypeface(typeface, Typeface.BOLD)
                })

                addView(TextView(this@MainActivity).apply {
                    text = "Una sezione non si è caricata. I dati non sono stati cancellati."
                    textSize = 14f
                    setTextColor(Ge360Brand.TextSecondary)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(10), 0, dp(8))
                })

                addView(TextView(this@MainActivity).apply {
                    text = "${error::class.java.simpleName}: ${error.message.orEmpty().take(160)}"
                    textSize = 12f
                    setTextColor(Ge360Brand.TextSecondary)
                    gravity = Gravity.CENTER
                    setPadding(0, 0, 0, dp(18))
                })

                addView(TextView(this@MainActivity).apply {
                    text = "Torna alla Home"
                    textSize = 14f
                    setTextColor(Ge360Brand.OnPrimary)
                    gravity = Gravity.CENTER
                    setTypeface(typeface, Typeface.BOLD)
                    setPadding(dp(20), dp(13), dp(20), dp(13))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(14).toFloat()
                        setColor(Ge360Brand.PrimaryDark)
                    }
                    setOnClickListener { showDestination(R.id.nav_home, force = true) }
                })
            },
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
    }

    private fun startNonCriticalServices() {
        if (servicesStarted || isFinishing || isDestroyed || RestoreRecoveryState.hasPending(this)) return
        servicesStarted = true

        runCatching { BackupScheduler.schedule(applicationContext) }
            .onFailure { Log.e("GE360_STARTUP", "Backup scheduler non avviato", it) }

        runCatching { JobsitePersistenceCoordinator.install(application) }
            .onFailure { Log.e("GE360_STARTUP", "Persistenza cantieri non avviata", it) }

        runCatching { JobsiteReplicaCoordinator.install(application) }
            .onFailure { Log.e("GE360_STARTUP", "Replica cantieri non avviata", it) }

        // Promemoria economico leggero: pianifica soltanto un AlarmManager, nessun DB viene aperto qui.
        runCatching { CollaboratorPaymentReminderScheduler.schedule(applicationContext) }
            .onFailure { Log.e("GE360_STARTUP", "Promemoria pagamento collaboratore non pianificato", it) }
    }

    private fun isKnownDestination(itemId: Int): Boolean = itemId == R.id.nav_home ||
        itemId == R.id.nav_cantieri ||
        itemId == R.id.nav_preventivi ||
        itemId == R.id.nav_rilievi ||
        itemId == R.id.nav_altro

    private fun showQuickAdd() {
        val actions = SmartNavigation.quickActions
        runCatching {
            AlertDialog.Builder(this)
                .setTitle("Cosa vuoi aggiungere?")
                .setItems(actions.map { it.label }.toTypedArray()) { _, which ->
                    actions.getOrNull(which)?.let { launchOperational(it.route) }
                }
                .setNeutralButton("Cerca in GE360") { _, _ -> showUniversalSearch() }
                .setNegativeButton("Chiudi", null)
                .show()
        }.onFailure { error ->
            Log.e("GE360_QUICK_ADD", "Quick add non disponibile", error)
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun openFloorPlans(view: View) {
        launchOperational(SmartNavigation.Route.FLOOR_PLANS)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            SmartNavigation.tabRoute(currentDestination) != null ->
                showDestination(R.id.nav_altro, force = true)
            currentDestination != R.id.nav_home ||
                supportFragmentManager.findFragmentById(R.id.mainContainer) is HomeFragment ->
                showDestination(R.id.nav_home, force = true)
            else -> super.onBackPressed()
        }
    }

    companion object {
        private const val STATE_DESTINATION = "main_destination"

        /** Altezza della barra in basso, senza contare gli inset di sistema. */
    }
}
