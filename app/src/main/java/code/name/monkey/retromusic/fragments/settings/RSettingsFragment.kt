package code.name.monkey.retromusic.fragments.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.provider.OpenableColumns
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import code.name.monkey.appthemehelper.common.prefs.supportv7.ATEListPreference
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.util.AppIconHelper
import code.name.monkey.retromusic.util.PreferenceUtil
import code.name.monkey.retromusic.util.Season
import code.name.monkey.retromusic.util.SeasonTheme
import code.name.monkey.retromusic.vocal.VocalSeparator
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** "R settings": every setting that belongs to the R Music additions, in one place. */
class RSettingsFragment : AbsSettingsFragment() {

    private var pickingSeason: Season? = null
    private var pickingAll = false

    private val pickSeasonFile =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            val season = pickingSeason
            val all = pickingAll
            pickingSeason = null
            pickingAll = false
            if ((season != null || all) && uri != null) {
                try {
                    // keep access to the file after the app restarts
                    requireContext().contentResolver
                        .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (e: Exception) {
                    // not every provider allows it; the file still works until the next restart
                }
                if (all) PreferenceUtil.seasonThemeAllUri = uri.toString()
                else PreferenceUtil.setSeasonThemeUri(season!!, uri.toString())
                updateSeasonSummaries()
            }
        }

    private fun pickFor(season: Season) {
        pickingSeason = season
        pickSeasonFile.launch(arrayOf("video/*", "image/*"))
    }

    private fun fileName(uri: Uri): String {
        try {
            requireContext().contentResolver.query(uri, null, null, null, null)?.use { c ->
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0 && c.moveToFirst()) return c.getString(i)
            }
        } catch (e: Exception) {
            // fall through
        }
        return uri.lastPathSegment ?: uri.toString()
    }

    private fun updateSeasonSummaries() {
        findPreference<Preference>(SeasonTheme.ALL_KEY)?.summary =
            PreferenceUtil.seasonThemeAllUri?.let { fileName(Uri.parse(it)) } ?: getString(R.string.season_file_not_set)
        Season.values().forEach { season ->
            val pref: Preference? = findPreference(season.prefKey)
            val uri = PreferenceUtil.seasonThemeUri(season)
            pref?.summary = if (uri == null) {
                getString(R.string.season_file_not_set)
            } else {
                fileName(Uri.parse(uri))
            }
        }
    }

    private fun setupSeasonPreferences() {
        updateSeasonSummaries()
        findPreference<Preference>(SeasonTheme.ALL_KEY)?.setOnPreferenceClickListener {
            if (PreferenceUtil.seasonThemeAllUri == null) {
                pickingAll = true
                pickSeasonFile.launch(arrayOf("video/*", "image/*"))
            } else {
                MaterialAlertDialogBuilder(requireContext())
                    .setItems(arrayOf(getString(R.string.season_choose_file), getString(R.string.season_remove_all))) { _, which ->
                        if (which == 0) {
                            pickingAll = true
                            pickSeasonFile.launch(arrayOf("video/*", "image/*"))
                        } else {
                            PreferenceUtil.seasonThemeAllUri = null
                            updateSeasonSummaries()
                        }
                    }
                    .show()
            }
            true
        }
        Season.values().forEach { season ->
            val pref: Preference? = findPreference(season.prefKey)
            pref?.setOnPreferenceClickListener {
                if (PreferenceUtil.seasonThemeUri(season) == null) {
                    pickFor(season)
                } else {
                    MaterialAlertDialogBuilder(requireContext())
                        .setItems(
                            arrayOf(
                                getString(R.string.season_choose_file),
                                getString(R.string.season_remove_file)
                            )
                        ) { _, which ->
                            if (which == 0) {
                                pickFor(season)
                            } else {
                                PreferenceUtil.setSeasonThemeUri(season, null)
                                updateSeasonSummaries()
                            }
                        }
                        .show()
                }
                true
            }
        }
    }

    override fun invalidateSettings() {
        setupSeasonPreferences()
        val appIcon: ATEListPreference? = findPreference(AppIconHelper.PREF_KEY)
        appIcon?.setOnPreferenceChangeListener { preference, newValue ->
            AppIconHelper.apply(requireContext(), newValue as String)
            setSummary(preference, newValue)
            true
        }
        if (appIcon != null && appIcon.summaryProvider == null) setSummary(appIcon)
        listOf(
            "mini_player_style", "mini_player_shape", "mini_player_size", "mini_player_background",
            "korean_pronunciation", "vocal_quality", "season_theme_force"
        ).forEach { key ->
            val pref = findPreference<Preference>(key) as? ATEListPreference
            // a list that already has a built-in summary provider must not get a second summary
            if (pref != null && pref.summaryProvider == null) {
                pref.setOnPreferenceChangeListener { p, v -> setSummary(p, v); true }
                setSummary(pref)
            }
        }
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        addPreferencesFromResource(R.xml.pref_r_settings)
    }

    private var refreshBattery: (() -> Unit)? = null

    override fun onResume() {
        super.onResume()
        refreshBattery?.invoke() // the user may have just allowed it in the system dialog
    }

    /** Why songs are missing: counts of what MediaStore holds and which rule drops the rest. */
    private fun setupLibraryDiagnostics() {
        findPreference<Preference>("library_diagnostics")?.setOnPreferenceClickListener {
            val ctx = requireContext()
            viewLifecycleOwner.lifecycleScope.launch {
                val text = withContext(Dispatchers.IO) { libraryReport(ctx) }
                MaterialAlertDialogBuilder(ctx)
                    .setTitle(R.string.r_library_diag_title)
                    .setMessage(text)
                    .setPositiveButton(android.R.string.copy) { _, _ ->
                        val cb = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cb.setPrimaryClip(android.content.ClipData.newPlainText("R Music library", text))
                    }
                    .setNegativeButton(android.R.string.ok, null)
                    .show()
            }
            true
        }
    }

    private fun libraryReport(ctx: Context): String {
        val uri = if (android.os.Build.VERSION.SDK_INT >= 29)
            android.provider.MediaStore.Audio.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL)
        else android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        fun count(sel: String?): String = try {
            ctx.contentResolver.query(uri, arrayOf("_id"), sel, null, null)?.use { it.count.toString() } ?: "null (no access)"
        } catch (e: Exception) { "error: ${e.javaClass.simpleName}" }
        val sb = StringBuilder()
        sb.appendLine("Android ${android.os.Build.VERSION.SDK_INT}")
        sb.appendLine("All audio rows: ${count(null)}")
        sb.appendLine("is_music=1: ${count("is_music=1")}")
        sb.appendLine("is_music=0: ${count("is_music=0")}")
        sb.appendLine("empty title: ${count("title IS NULL OR title=''")}")
        sb.appendLine("is_music=1 and title ok (R Music rule): ${count("is_music=1 AND title != ''")}")
        sb.appendLine("is_trashed=1: ${count("is_trashed=1")}")
        sb.appendLine("is_pending=1: ${count("is_pending=1")}")
        sb.appendLine("duration<=0 or null: ${count("duration IS NULL OR duration<=0")}")
        sb.appendLine("no artist (null/empty): ${count("artist IS NULL OR artist=''")}")
        sb.append(runCatching { code.name.monkey.retromusic.util.LibraryRescan.report(ctx) }.getOrDefault("scan report failed\n"))
        sb.appendLine("Min length filter: ${PreferenceUtil.filterLength}s, whitelist: ${PreferenceUtil.isWhiteList}")
        sb.appendLine("Blacklist: ${code.name.monkey.retromusic.providers.BlacklistStore.getInstance(ctx).paths}")
        runCatching {
            ctx.contentResolver.query(
                uri, arrayOf("_id", "title", "artist", "_display_name", "is_music", "duration"),
                "NOT (is_music=1 AND title != '')", null, "date_modified DESC"
            )?.use { c ->
                sb.appendLine("--- first rows R Music drops ---")
                var i = 0
                while (c.moveToNext() && i < 8) {
                    sb.appendLine("${c.getString(3)} | title=${c.getString(1)} | artist=${c.getString(2)} | music=${c.getString(4)} | ${c.getString(5)}")
                    i++
                }
            }
        }
        return sb.toString()
    }

    /** What the music service did to its notification (why it vanished). Copy it and send it. */
    private fun setupServiceLogPreference() {
        val pref = findPreference<Preference>("service_log") ?: return
        pref.setOnPreferenceClickListener {
            val ctx = requireContext()
            val text = code.name.monkey.retromusic.service.ServiceLog.read(ctx)
                .ifBlank { getString(R.string.r_service_log_empty) }
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.r_service_log_title)
                .setMessage(text)
                .setPositiveButton(android.R.string.copy) { _, _ ->
                    val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE)
                        as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("R Music log", text))
                }
                .setNegativeButton(android.R.string.ok, null)
                .show()
            true
        }
    }

    /** The phone (Xiaomi especially) kills the player in the background and the notification goes with it. */
    private fun setupBatteryPreference() {
        val pref = findPreference<Preference>("battery_unrestricted") ?: return
        val ctx = requireContext()
        refreshBattery = {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
            pref.summary = getString(
                if (pm.isIgnoringBatteryOptimizations(ctx.packageName)) R.string.r_battery_ok
                else R.string.r_battery_summary
            )
        }
        refreshBattery?.invoke()
        pref.setOnPreferenceClickListener {
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + ctx.packageName)
                    )
                )
            } catch (e: Exception) {
                runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            }
            true
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupBatteryPreference()
        setupServiceLogPreference()
        setupLibraryDiagnostics()
        findPreference<Preference>("clear_vocal_stems")?.let { pref ->
            val ctx = requireContext()
            fun refresh() {
                val mb = VocalSeparator.stemsSize(ctx) / 1_000_000
                pref.summary = getString(R.string.pref_clear_vocal_stems_summary, mb)
            }
            refresh()
            pref.setOnPreferenceClickListener {
                VocalSeparator.clearStems(ctx)
                refresh()
                true
            }
        }
    }
}
