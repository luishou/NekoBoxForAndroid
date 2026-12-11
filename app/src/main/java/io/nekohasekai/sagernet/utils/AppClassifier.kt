package io.nekohasekai.sagernet.utils

import android.content.pm.PackageManager
import android.os.Build
import io.nekohasekai.sagernet.ktx.app
import moe.matsuri.nb4a.utils.NGUtil

/**
 * Classifies installed apps so the per-app proxy list can be filled automatically.
 *
 * Priority:
 * 1. explicit must-proxy package list (apps such as X, ChatGPT, Google, Telegram)
 * 2. explicit domestic package list (apps that should stay direct)
 * 3. installer package (foreign or domestic app store)
 * 4. system apps default to direct
 * 5. everything else stays direct (conservative, to avoid breaking domestic apps)
 */
object AppClassifier {

    enum class Category {
        MUST_PROXY,
        DIRECT,
        FOREIGN_STORE,
        DOMESTIC_STORE,
        SYSTEM,
        UNKNOWN,
    }

    enum class Mode {
        RECOMMENDED,
        MUST_ONLY,
    }

    private fun loadPackageList(fileName: String): Set<String> = try {
        NGUtil.readTextFromAssets(app, fileName)
            .lineSequence()
            .map(String::trim)
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toHashSet()
    } catch (_: Exception) {
        emptySet()
    }

    private val mustProxyPackages by lazy { loadPackageList("proxy_packagename.txt") }
    private val directPackages by lazy { loadPackageList("direct_packagename.txt") }
    private val foreignInstallers by lazy { loadPackageList("proxy_installer.txt") }
    private val domesticInstallers by lazy { loadPackageList("direct_installer.txt") }

    @Suppress("DEPRECATION")
    fun installerOf(pm: PackageManager, packageName: String): String? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            pm.getInstallSourceInfo(packageName).installingPackageName
        } else {
            pm.getInstallerPackageName(packageName)
        }
    } catch (_: Exception) {
        null
    }

    fun classify(
        packageName: String,
        installer: String?,
        isSystem: Boolean,
    ): Category {
        if (packageName in mustProxyPackages) return Category.MUST_PROXY
        if (packageName in directPackages) return Category.DIRECT
        if (installer != null && installer in foreignInstallers) return Category.FOREIGN_STORE
        if (installer != null && installer in domesticInstallers) return Category.DOMESTIC_STORE
        if (isSystem) return Category.SYSTEM
        return Category.UNKNOWN
    }

    fun shouldProxy(category: Category, mode: Mode): Boolean = when (category) {
        Category.MUST_PROXY -> true
        Category.FOREIGN_STORE -> mode == Mode.RECOMMENDED
        else -> false
    }
}
