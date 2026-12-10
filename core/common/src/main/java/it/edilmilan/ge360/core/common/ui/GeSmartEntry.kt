package it.edilmilan.ge360.core.common.ui

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.CheckedTextView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** A section stays mounted when collapsed, so unsaved edits are not reset. */
fun Context.geAdvancedSection(parent: LinearLayout, body: View,
                              initiallyExpanded: Boolean, label: String) {
    var expanded = initiallyExpanded
    fun update(button: TextView) {
        body.visibility = if (expanded) View.VISIBLE else View.GONE
        button.text = if (expanded) "− Meno opzioni" else "+ " + label
        button.contentDescription = if (expanded) "Nascondi " + label else "Mostra " + label
    }
    val toggle = geSecondaryButton(label) {}
    toggle.setOnClickListener { expanded = !expanded; update(toggle) }
    update(toggle)
    parent.addView(toggle, LinearLayout.LayoutParams(-1, -2))
    parent.addView(body, LinearLayout.LayoutParams(-1, -2))
}

/** Searchable selector: duplicates retain independent original indices; no auto-selection on search. */
fun Context.geSearchChoice(title: String, labels: List<String>, selected: Int = -1,
                           fixedCount: Int = 0, onSelect: (Int) -> Unit) {
    if (labels.isEmpty()) return
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(GeSpace.LG), dp(GeSpace.SM), dp(GeSpace.LG), dp(GeSpace.SM))
    }
    val search = geSearchInput("Cerca…")
    val list = ListView(this).apply {
        choiceMode = ListView.CHOICE_MODE_SINGLE
        dividerHeight = 1
    }
    val empty = geSignatureText("Nessun risultato", GeType.BODY_SM)
    val adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_single_choice, mutableListOf()) {
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            super.getView(position, convertView, parent).also { row ->
                (row as? CheckedTextView)?.apply {
                    isSingleLine = false
                    maxLines = Int.MAX_VALUE
                    ellipsize = null
                    minimumHeight = dp(GeTouch.MINIMUM)
                }
            }
    }
    list.adapter = adapter
    root.addView(search)
    root.addView(empty)
    val availableHeight = (resources.configuration.screenHeightDp / 3).coerceIn(96, 300)
    root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(availableHeight)))
    var visible = emptyList<Int>()
    fun refresh(query: String) {
        visible = GeSmartEntryPolicy.matchingIndices(query, labels, fixedCount)
        list.clearChoices()
        adapter.clear()
        adapter.addAll(visible.map { labels[it] })
        adapter.notifyDataSetChanged()
        val checked = visible.indexOf(selected)
        if (checked >= 0) list.setItemChecked(checked, true)
        empty.visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE
    }
    refresh("")
    search.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refresh(s.toString())
        override fun afterTextChanged(s: Editable?) = Unit
    })
    val dialog = MaterialAlertDialogBuilder(this).setTitle(title).setView(root)
        .setNegativeButton("Annulla", null).create()
    list.setOnItemClickListener { _, _, position, _ ->
        val original = visible.getOrNull(position) ?: return@setOnItemClickListener
        dialog.dismiss()
        onSelect(original)
    }
    dialog.show()
    dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
        android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
}
