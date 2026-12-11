package io.nekohasekai.sagernet.ui

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import androidx.preference.EditTextPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreference
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.ktx.needReload
import io.nekohasekai.sagernet.utils.SmartRoute

class SmartRoutePreferenceFragment : PreferenceFragmentCompat() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        preferenceManager.preferenceDataStore = DataStore.configurationStore
        addPreferencesFromResource(R.xml.smart_route_preferences)

        findPreference<SwitchPreference>(Key.SMART_ROUTE)?.setOnPreferenceChangeListener { _, _ ->
            needReload()
            true
        }

        findPreference<SwitchPreference>(Key.BYPASS_MAINLAND)?.setOnPreferenceChangeListener { _, _ ->
            needReload()
            true
        }

        findPreference<SwitchPreference>(Key.BYPASS_LAN)?.setOnPreferenceChangeListener { _, newValue ->
            DataStore.bypassLanInCore = newValue as Boolean
            needReload()
            true
        }

        val directDomains = findPreference<EditTextPreference>(Key.CUSTOM_DIRECT_DOMAINS)
        val proxyDomains = findPreference<EditTextPreference>(Key.CUSTOM_PROXY_DOMAINS)
        for (preference in listOfNotNull(directDomains, proxyDomains)) {
            preference.setOnBindEditTextListener {
                it.inputType =
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                it.minLines = 6
                it.gravity = Gravity.TOP or Gravity.START
            }
            preference.setOnPreferenceChangeListener { _, _ ->
                needReload()
                true
            }
            preference.summaryProvider =
                Preference.SummaryProvider<EditTextPreference> { pref ->
                    val count = SmartRoute.parseDomains(pref.text ?: "").size
                    if (count == 0) {
                        getString(R.string.smart_route_domain_empty)
                    } else {
                        getString(R.string.smart_route_domain_count, count)
                    }
                }
        }

        findPreference<Preference>("proxyAppsEntry")?.setOnPreferenceClickListener {
            startActivity(Intent(requireContext(), AppManagerActivity::class.java))
            true
        }

        findPreference<Preference>("advancedRules")?.setOnPreferenceClickListener {
            (requireActivity() as? MainActivity)?.displayFragment(RouteFragment())
            true
        }
    }

}
