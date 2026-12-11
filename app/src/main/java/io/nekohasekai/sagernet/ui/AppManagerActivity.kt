package io.nekohasekai.sagernet.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.util.SparseBooleanArray
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Filter
import android.widget.Filterable
import androidx.annotation.UiThread
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.util.contains
import androidx.core.util.set
import androidx.core.view.ViewCompat
import androidx.core.widget.addTextChangedListener
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.color.MaterialColors
import com.google.android.material.snackbar.Snackbar
import com.simplecityapps.recyclerview_fastscroll.views.FastScrollRecyclerView
import io.nekohasekai.sagernet.BuildConfig
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.databinding.LayoutAppsBinding
import io.nekohasekai.sagernet.databinding.LayoutAppsItemBinding
import io.nekohasekai.sagernet.databinding.LayoutSmartSelectSheetBinding
import io.nekohasekai.sagernet.ktx.crossFadeFrom
import io.nekohasekai.sagernet.ktx.onMainDispatcher
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.utils.AppClassifier
import io.nekohasekai.sagernet.utils.PackageCache
import io.nekohasekai.sagernet.widget.ListListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import com.google.android.material.R as MaterialR

class AppManagerActivity : ThemedActivity() {
    companion object {
        @SuppressLint("StaticFieldLeak")
        private var instance: AppManagerActivity? = null
        private const val SWITCH = "switch"

        private val cachedApps
            get() = PackageCache.installedPackages.toMutableMap().apply {
                remove(BuildConfig.APPLICATION_ID)
            }
    }

    private enum class AppFilter {
        ALL,
        PROXIED,
        RECOMMENDED,
        FOREIGN_STORE,
        DIRECT,
    }

    private class ProxiedApp(
        private val pm: PackageManager,
        private val appInfo: ApplicationInfo,
        val packageName: String,
    ) {
        val name: CharSequence = appInfo.loadLabel(pm)    // cached for sorting
        val icon: Drawable get() = appInfo.loadIcon(pm)
        val uid get() = appInfo.uid
        val sys get() = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        val installer: String? = AppClassifier.installerOf(pm, packageName)
        val category: AppClassifier.Category =
            AppClassifier.classify(packageName, installer, sys)
    }

    private inner class AppViewHolder(val binding: LayoutAppsItemBinding) :
        RecyclerView.ViewHolder(binding.root),
        View.OnClickListener {

        private lateinit var item: ProxiedApp

        init {
            binding.content.setOnClickListener(this)
        }

        fun bind(app: ProxiedApp) {
            item = app
            binding.itemicon.setImageDrawable(app.icon)
            binding.title.text = app.name
            binding.desc.text = app.packageName

            val category = when (app.category) {
                AppClassifier.Category.MUST_PROXY ->
                    R.string.app_category_must_proxy to R.color.app_category_must_proxy

                AppClassifier.Category.FOREIGN_STORE ->
                    R.string.app_category_foreign_store to R.color.app_category_foreign_store

                AppClassifier.Category.DIRECT ->
                    R.string.app_category_direct to R.color.app_category_direct

                AppClassifier.Category.DOMESTIC_STORE ->
                    R.string.app_category_domestic_store to R.color.app_category_domestic_store

                AppClassifier.Category.SYSTEM,
                AppClassifier.Category.UNKNOWN,
                -> null
            }
            if (category != null) {
                binding.categoryBadge.visibility = View.VISIBLE
                binding.categoryBadge.setText(category.first)
                val color = ContextCompat.getColor(binding.root.context, category.second)
                binding.categoryBadge.setTextColor(color)
                binding.categoryBadge.backgroundTintList = ColorStateList.valueOf(
                    ColorUtils.setAlphaComponent(color, 0x1F)
                )
            } else {
                binding.categoryBadge.visibility = View.GONE
            }

            updateCheckedState()
        }

        fun handlePayload(payloads: List<String>) {
            if (payloads.contains(SWITCH)) updateCheckedState()
        }

        private fun updateCheckedState() {
            binding.itemcheck.isChecked = isProxiedApp(item)
            binding.itemcheck.isEnabled = DataStore.proxyApps
        }

        override fun onClick(v: View?) {
            if (!DataStore.proxyApps) return
            if (isProxiedApp(item)) proxiedUids.delete(item.uid) else proxiedUids[item.uid] = true
            DataStore.individual = apps.filter { isProxiedApp(it) }
                .joinToString("\n") { it.packageName }
            updateSummary()
            appsAdapter.refilter()
        }
    }

    private inner class AppsAdapter : RecyclerView.Adapter<AppViewHolder>(),
        Filterable,
        FastScrollRecyclerView.SectionedAdapter {
        var filteredApps = apps
        var filterMode = AppFilter.ALL

        suspend fun reload() {
            PackageCache.reload()
            apps = cachedApps.mapNotNull { (packageName, packageInfo) ->
                coroutineContext[Job]!!.ensureActive()
                packageInfo.applicationInfo?.let { ProxiedApp(packageManager, it, packageName) }
            }.sortedWith(compareBy({ !isProxiedApp(it) }, { it.name.toString() }))
        }

        fun refilter() {
            filter.filter(binding.search.text?.toString() ?: "")
        }

        override fun onBindViewHolder(holder: AppViewHolder, position: Int) =
            holder.bind(filteredApps[position])

        override fun onBindViewHolder(holder: AppViewHolder, position: Int, payloads: List<Any>) {
            if (payloads.isNotEmpty()) {
                @Suppress("UNCHECKED_CAST")
                holder.handlePayload(payloads as List<String>)
                return
            }

            onBindViewHolder(holder, position)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppViewHolder =
            AppViewHolder(LayoutAppsItemBinding.inflate(layoutInflater, parent, false))

        override fun getItemCount(): Int = filteredApps.size

        private fun submitList(newList: List<ProxiedApp>) {
            val oldList = filteredApps
            val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                override fun getOldListSize() = oldList.size

                override fun getNewListSize() = newList.size

                override fun areItemsTheSame(oldPosition: Int, newPosition: Int): Boolean =
                    oldList[oldPosition].packageName == newList[newPosition].packageName

                override fun areContentsTheSame(oldPosition: Int, newPosition: Int): Boolean {
                    val old = oldList[oldPosition]
                    val new = newList[newPosition]
                    return old.name == new.name && old.category == new.category
                }
            })
            filteredApps = newList
            diff.dispatchUpdatesTo(this)
            notifyItemRangeChanged(0, itemCount, SWITCH)
        }

        private val filterImpl = object : Filter() {
            override fun performFiltering(constraint: CharSequence) = FilterResults().apply {
                var result = if (constraint.isEmpty()) apps else apps.filter {
                    it.name.contains(constraint, true) || it.packageName.contains(
                        constraint, true
                    ) || it.uid.toString().contains(constraint)
                }
                result = when (filterMode) {
                    AppFilter.ALL -> result
                    AppFilter.PROXIED -> result.filter { isProxiedApp(it) }
                    AppFilter.RECOMMENDED -> result.filter {
                        it.category == AppClassifier.Category.MUST_PROXY ||
                            it.category == AppClassifier.Category.FOREIGN_STORE
                    }

                    AppFilter.FOREIGN_STORE -> result.filter {
                        it.category == AppClassifier.Category.FOREIGN_STORE
                    }

                    AppFilter.DIRECT -> result.filter {
                        it.category == AppClassifier.Category.DIRECT ||
                            it.category == AppClassifier.Category.DOMESTIC_STORE
                    }
                }
                if (!sysApps) result = result.filter { !it.sys }
                count = result.size
                values = result
            }

            override fun publishResults(constraint: CharSequence, results: FilterResults) {
                @Suppress("UNCHECKED_CAST")
                submitList(results.values as List<ProxiedApp>)
            }
        }

        override fun getFilter(): Filter = filterImpl

        override fun getSectionName(position: Int): String {
            return filteredApps[position].name.firstOrNull()?.toString() ?: ""
        }

    }

    private val loading by lazy { findViewById<View>(R.id.loading) }

    private lateinit var binding: LayoutAppsBinding
    private val proxiedUids = SparseBooleanArray()
    private var loader: Job? = null
    private var apps = emptyList<ProxiedApp>()
    private val appsAdapter = AppsAdapter()
    private var suppressModeChange = false

    private fun initProxiedUids(str: String = DataStore.individual) {
        proxiedUids.clear()
        val apps = cachedApps
        for (line in str.lineSequence()) {
            val app = (apps[line] ?: continue)
            val uid = app.applicationInfo?.uid ?: continue
            proxiedUids[uid] = true
        }
    }

    private fun isProxiedApp(app: ProxiedApp) = proxiedUids[app.uid]

    @UiThread
    private fun loadApps() {
        loader?.cancel()
        loader = lifecycleScope.launchWhenCreated {
            loading.crossFadeFrom(binding.list)
            val adapter = binding.list.adapter as AppsAdapter
            withContext(Dispatchers.IO) { adapter.reload() }
            adapter.filter.filter(binding.search.text?.toString() ?: "")
            updateSummary()
            if (apps.isEmpty()) {
                binding.list.visibility = View.GONE
                binding.appPlaceholder.root.crossFadeFrom(loading)
            } else {
                binding.list.crossFadeFrom(loading)
            }
        }
    }

    private fun updateSummary() {
        if (!DataStore.proxyApps) {
            binding.appSummary.visibility = View.GONE
            return
        }
        binding.appSummary.visibility = View.VISIBLE
        val proxied = apps.count { isProxiedApp(it) }
        val recommended = apps.count {
            it.category == AppClassifier.Category.MUST_PROXY ||
                it.category == AppClassifier.Category.FOREIGN_STORE
        }
        binding.appSummary.text = getString(
            if (DataStore.bypass) R.string.app_summary_bypass else R.string.app_summary,
            proxied,
            recommended
        )
    }

    private fun promptReload() {
        if (DataStore.serviceState.started) {
            Snackbar.make(binding.list, R.string.need_reload, Snackbar.LENGTH_LONG)
                .setAction(R.string.apply) { SagerNet.reloadService() }
                .show()
        }
    }

    private fun updateModeUi() {
        val enabled = DataStore.proxyApps
        binding.appProxyModeHint.setText(
            when {
                !enabled -> R.string.app_mode_all_hint
                DataStore.bypass -> R.string.app_mode_bypass_hint
                else -> R.string.app_mode_selected_hint
            }
        )
        binding.search.isEnabled = enabled
        binding.autoSelectProxyApps.isEnabled = enabled
        binding.autoSelectProxyApps.visibility = if (enabled) View.VISIBLE else View.GONE
        binding.appFilterProxied.setText(
            if (DataStore.bypass) R.string.app_filter_bypassed else R.string.app_filter_proxied
        )
        for (i in 0 until binding.appFilterGroup.childCount) {
            binding.appFilterGroup.getChildAt(i).isEnabled = enabled
        }
        binding.list.alpha = if (enabled) 1f else 0.5f
        updateSummary()
        appsAdapter.notifyItemRangeChanged(0, appsAdapter.itemCount, SWITCH)
    }

    private fun styleModeButtons() {
        val primary = MaterialColors.getColor(
            binding.bypassGroup, MaterialR.attr.colorPrimary
        )
        val onSurface = MaterialColors.getColor(
            binding.bypassGroup, MaterialR.attr.colorOnSurface
        )
        val checkedState = intArrayOf(android.R.attr.state_checked)
        val defaultState = intArrayOf()
        val background = ColorStateList(
            arrayOf(checkedState, defaultState),
            intArrayOf(
                ColorUtils.setAlphaComponent(primary, 0x1F),
                Color.TRANSPARENT,
            )
        )
        val text = ColorStateList(
            arrayOf(checkedState, defaultState),
            intArrayOf(
                primary,
                ColorUtils.setAlphaComponent(onSurface, 0x99),
            )
        )
        val stroke = ColorStateList(
            arrayOf(checkedState, defaultState),
            intArrayOf(
                primary,
                ColorUtils.setAlphaComponent(onSurface, 0x33),
            )
        )
        listOf(
            binding.appProxyModeDisable,
            binding.appProxyModeOn,
            binding.appProxyModeBypass,
        ).forEach {
            it.backgroundTintList = background
            it.setTextColor(text)
            it.strokeColor = stroke
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = LayoutAppsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.appPlaceholder.openSettings.setOnClickListener {
            val intent =
                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = android.net.Uri.fromParts("package", packageName, null)
                }
            startActivity(intent)
        }

        setSupportActionBar(binding.toolbar)
        supportActionBar?.apply {
            setTitle(R.string.proxied_apps)
            setDisplayHomeAsUpEnabled(true)
            setHomeAsUpIndicator(R.drawable.ic_navigation_close)
        }

        val initialMode = when {
            !DataStore.proxyApps -> R.id.appProxyModeDisable
            DataStore.bypass -> R.id.appProxyModeBypass
            else -> R.id.appProxyModeOn
        }
        binding.bypassGroup.check(initialMode)
        styleModeButtons()
        binding.bypassGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || suppressModeChange) return@addOnButtonCheckedListener
            when (checkedId) {
                R.id.appProxyModeDisable -> {
                    DataStore.proxyApps = false
                    DataStore.dirty = true
                    updateModeUi()
                    promptReload()
                }

                R.id.appProxyModeOn -> {
                    DataStore.proxyApps = true
                    DataStore.bypass = false
                    DataStore.dirty = true
                    updateModeUi()
                    promptReload()
                }

                R.id.appProxyModeBypass -> {
                    DataStore.proxyApps = true
                    DataStore.bypass = true
                    DataStore.dirty = true
                    updateModeUi()
                    promptReload()
                }
            }
        }
        binding.autoSelectProxyApps.setOnClickListener { selectProxyApp() }

        initProxiedUids()
        binding.list.layoutManager = LinearLayoutManager(this, RecyclerView.VERTICAL, false)
        binding.list.itemAnimator = DefaultItemAnimator()
        binding.list.adapter = appsAdapter

        ViewCompat.setOnApplyWindowInsetsListener(binding.root, ListListener)

        binding.search.addTextChangedListener {
            appsAdapter.filter.filter(it?.toString() ?: "")
        }

        binding.appFilterGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            appsAdapter.filterMode = when (checkedIds.firstOrNull()) {
                R.id.appFilterProxied -> AppFilter.PROXIED
                R.id.appFilterRecommended -> AppFilter.RECOMMENDED
                R.id.appFilterForeignStore -> AppFilter.FOREIGN_STORE
                R.id.appFilterDirect -> AppFilter.DIRECT
                else -> AppFilter.ALL
            }
            appsAdapter.refilter()
        }

        instance = this
        updateModeUi()
        loadApps()
    }

    private var sysApps = true

    override fun onResume() {
        super.onResume()
        if (!::binding.isInitialized) return
        val target = when {
            !DataStore.proxyApps -> R.id.appProxyModeDisable
            DataStore.bypass -> R.id.appProxyModeBypass
            else -> R.id.appProxyModeOn
        }
        if (binding.bypassGroup.checkedButtonId != target) {
            suppressModeChange = true
            binding.bypassGroup.check(target)
            suppressModeChange = false
        }
        updateModeUi()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.per_app_proxy_menu, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_show_system_apps)?.isChecked = sysApps
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_show_system_apps -> {
                sysApps = !sysApps
                item.isChecked = sysApps
                appsAdapter.refilter()
                return true
            }

            R.id.action_invert_selections -> {
                runOnDefaultDispatcher {
                    val proxiedUidsOld = proxiedUids.clone()
                    for (app in apps) {
                        if (proxiedUidsOld.contains(app.uid)) {
                            proxiedUids.delete(app.uid)
                        } else {
                            proxiedUids[app.uid] = true
                        }
                    }
                    DataStore.individual = apps.filter { isProxiedApp(it) }
                        .joinToString("\n") { it.packageName }
                    apps = apps.sortedWith(compareBy({ !isProxiedApp(it) }, { it.name.toString() }))
                    onMainDispatcher {
                        updateSummary()
                        appsAdapter.refilter()
                    }
                }

                return true
            }

            R.id.action_clear_selections -> {
                runOnDefaultDispatcher {
                    proxiedUids.clear()
                    DataStore.individual = ""
                    apps = apps.sortedWith(compareBy({ !isProxiedApp(it) }, { it.name.toString() }))
                    onMainDispatcher {
                        updateSummary()
                        appsAdapter.refilter()
                    }
                }
                return true
            }

            R.id.action_export_clipboard -> {
                val success =
                    SagerNet.trySetPrimaryClip("${DataStore.bypass}\n${DataStore.individual}")
                Snackbar.make(
                    binding.list,
                    if (success) R.string.action_export_msg else R.string.action_export_err,
                    Snackbar.LENGTH_LONG
                ).show()
                return true
            }

            R.id.action_import_clipboard -> {
                val proxiedAppString =
                    SagerNet.clipboard.primaryClip?.getItemAt(0)?.text?.toString()
                if (!proxiedAppString.isNullOrEmpty()) {
                    val i = proxiedAppString.indexOf('\n')
                    try {
                        val (enabled, apps) = if (i < 0) {
                            proxiedAppString to ""
                        } else proxiedAppString.substring(
                            0, i
                        ) to proxiedAppString.substring(i + 1)
                        binding.bypassGroup.check(
                            if (enabled.toBoolean()) R.id.appProxyModeBypass
                            else R.id.appProxyModeOn
                        )
                        DataStore.individual = apps
                        Snackbar.make(
                            binding.list, R.string.action_import_msg, Snackbar.LENGTH_LONG
                        ).show()
                        initProxiedUids(apps)
                        updateSummary()
                        appsAdapter.refilter()
                        return true
                    } catch (_: IllegalArgumentException) {
                    }
                }
                Snackbar.make(binding.list, R.string.action_import_err, Snackbar.LENGTH_LONG).show()
            }
        }
        return super.onOptionsItemSelected(item)
    }

    private fun selectProxyApp() {
        if (!DataStore.proxyApps || apps.isEmpty()) return

        val bypass = DataStore.bypass
        fun selectedCount(mode: AppClassifier.Mode): Int = apps.count {
            val shouldProxy = AppClassifier.shouldProxy(it.category, mode)
            if (bypass) !shouldProxy else shouldProxy
        }

        val dialog = BottomSheetDialog(this)
        val sheet = LayoutSmartSelectSheetBinding.inflate(layoutInflater)
        val recommendedCount = selectedCount(AppClassifier.Mode.RECOMMENDED)
        val mustOnlyCount = selectedCount(AppClassifier.Mode.MUST_ONLY)
        sheet.recommendedDesc.text = getString(
            R.string.smart_select_recommended_desc, recommendedCount
        )
        sheet.mustOnlyDesc.text = getString(
            R.string.smart_select_must_only_desc, mustOnlyCount
        )
        sheet.smartModeNote.visibility = if (bypass) View.VISIBLE else View.GONE
        sheet.smartModeNote.setText(R.string.smart_select_bypass_note)
        sheet.applySelection.setOnClickListener {
            val mode = if (sheet.smartModeMustOnly.isChecked) {
                AppClassifier.Mode.MUST_ONLY
            } else {
                AppClassifier.Mode.RECOMMENDED
            }
            dialog.dismiss()
            applySmartSelection(mode)
        }
        sheet.cancelSelection.setOnClickListener { dialog.dismiss() }
        dialog.setContentView(sheet.root)
        dialog.show()
    }

    private fun applySmartSelection(mode: AppClassifier.Mode) {
        val currentApps = apps
        if (currentApps.isEmpty()) return

        runOnDefaultDispatcher {
            val needProxy = HashSet<String>()
            for (app in currentApps) {
                if (AppClassifier.shouldProxy(app.category, mode)) {
                    needProxy.add(app.packageName)
                }
            }

            onMainDispatcher {
                val bypass = DataStore.bypass
                proxiedUids.clear()
                for (app in currentApps) {
                    val shouldProxy = app.packageName in needProxy
                    if (if (bypass) !shouldProxy else shouldProxy) {
                        proxiedUids[app.uid] = true
                    }
                }
                DataStore.individual =
                    currentApps.filter { isProxiedApp(it) }.joinToString("\n") { it.packageName }
                apps = currentApps.sortedWith(
                    compareBy({ !isProxiedApp(it) }, { it.name.toString() })
                )
                updateSummary()
                appsAdapter.refilter()
                Snackbar.make(
                    binding.list,
                    getString(R.string.smart_select_summary_applied, proxiedUids.size()),
                    Snackbar.LENGTH_LONG,
                ).show()
                promptReload()
            }
        }
    }

    override fun supportNavigateUpTo(upIntent: Intent) =
        super.supportNavigateUpTo(upIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))

    override fun onKeyUp(keyCode: Int, event: KeyEvent?) =
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (binding.toolbar.isOverflowMenuShowing) {
                binding.toolbar.hideOverflowMenu()
            } else {
                binding.toolbar.showOverflowMenu()
            }
        } else {
            super.onKeyUp(keyCode, event)
        }

    override fun onDestroy() {
        instance = null
        loader?.cancel()
        super.onDestroy()
    }
}
