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
import kotlinx.coroutines.launch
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

    /** What the music service did to its notification (why it vanished). Copy it and send it. */
    private val artistMerger = code.name.monkey.retromusic.fragments.artists.ArtistMerger(this)

    /** Finds songs whose artist was changed by a merge and offers to write the original names back. */
    private fun setupFixArtistNames() {
        findPreference<Preference>("fix_artist_names")?.setOnPreferenceClickListener {
            val ctx = requireContext()
            viewLifecycleOwner.lifecycleScope.launch {
                val groups = code.name.monkey.retromusic.fragments.artists.ArtistMerger.findOriginalNames()
                if (groups.isEmpty()) {
                    MaterialAlertDialogBuilder(ctx).setMessage(R.string.r_fix_artists_none)
                        .setPositiveButton(android.R.string.ok, null).show()
                    return@launch
                }
                val names = groups.keys.toList()
                val labels = names.map { n ->
                    val songs = groups.getValue(n)
                    val cur = songs.map { it.artistName }.distinct().take(2).joinToString("، ")
                    "$n  ←  $cur  (${songs.size})"
                }.toTypedArray()
                val checked = BooleanArray(names.size) { groups.getValue(names[it]).size <= 30 }
                MaterialAlertDialogBuilder(ctx)
                    .setTitle(R.string.r_fix_artists_title)
                    .setMultiChoiceItems(labels, checked) { _, i, c -> checked[i] = c }
                    .setPositiveButton(R.string.r_fix_artists_apply) { _, _ ->
                        val chosen = names.indices.filter { checked[it] }
                            .associate { names[it] to groups.getValue(names[it]) }
                        if (chosen.isNotEmpty()) artistMerger.restoreNames(chosen) {
                            context?.let { c -> android.widget.Toast.makeText(c, R.string.r_fix_artists_done, android.widget.Toast.LENGTH_LONG).show() }
                        }
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
            true
        }
    }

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
        setupFixArtistNames()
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
