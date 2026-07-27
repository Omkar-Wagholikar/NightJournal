package com.example.nightjournal

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.app.DatePickerDialog
import android.content.Intent
import android.content.res.Resources
import android.os.Bundle
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.appcompat.app.AppCompatActivity
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.setupWithNavController
import com.example.nightjournal.databinding.ActivityMainBinding
import com.example.nightjournal.ui.entry.NewEntryActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.example.nightjournal.utils.ThemeManager
import java.time.LocalDate
import java.util.Calendar

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var navController: androidx.navigation.NavController

    private var fabMenuOpen = false
    private var fabAnimator: AnimatorSet? = null

    // Force-apply the user's chosen theme variant on top of the manifest theme.
    override fun getTheme(): Resources.Theme =
        super.getTheme().also {
            it.applyStyle(ThemeManager.getTheme(this).themeResId, true)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        ThemeManager.applyNightMode(this)
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setupNavigation()
        setupFab()
    }

    private fun setupNavigation() {
        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment) as NavHostFragment
        navController = navHostFragment.navController
        binding.bottomNav.setupWithNavController(navController)
    }

    private fun setupFab() {
        binding.fabNewEntry.setOnClickListener {
            if (fabMenuOpen) closeFabMenu() else openFabMenu()
        }
        binding.scrimFab.setOnClickListener { closeFabMenu() }

        binding.fabYesterday.setOnClickListener {
            resetFabMenuImmediate()
            launchNewEntry(LocalDate.now().minusDays(1))
        }
        binding.fabToday.setOnClickListener {
            resetFabMenuImmediate()
            launchNewEntry(LocalDate.now())
        }
        binding.fabOtherDay.setOnClickListener {
            // Date-picker stays inside this activity — close with animation for feel.
            closeFabMenu()
            showDatePickerForNewEntry()
        }
    }

    private fun launchNewEntry(date: LocalDate?) {
        val intent = Intent(this, NewEntryActivity::class.java)
        if (date != null) intent.putExtra(NewEntryActivity.EXTRA_DATE, date.toString())
        startActivity(intent)
    }

    private fun showDatePickerForNewEntry() {
        val today = Calendar.getInstance()
        DatePickerDialog(
            this,
            { _, year, month, day ->
                launchNewEntry(LocalDate.of(year, month + 1, day))
            },
            today.get(Calendar.YEAR),
            today.get(Calendar.MONTH),
            today.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    // ── Radial FAB menu animation ────────────────────────────────────────────

    private fun openFabMenu() {
        if (fabMenuOpen) return
        fabMenuOpen = true
        fabAnimator?.cancel()

        // Spread the minis along the UPPER half of a circle so left/right sit
        // above the bottom nav bar, leaving room for their labels just under
        // each FAB without colliding with the screen edge.
        // Angles 150° / 90° / 30° (math convention).
        val radiusPx = dp(128f)
        val cosThirty = 0.866f   // cos 30°
        val halfHeightSplit = 0.5f
        val leftX  = -radiusPx * cosThirty
        val leftY  = -radiusPx * halfHeightSplit
        val rightX = radiusPx * cosThirty
        val rightY = -radiusPx * halfHeightSplit
        val topY   = -radiusPx

        val animatedViews = listOf(
            binding.fabYesterday, binding.fabToday, binding.fabOtherDay,
            binding.labelYesterday, binding.labelToday, binding.labelOtherDay
        )
        animatedViews.forEach { it.visibility = View.VISIBLE }
        binding.scrimFab.visibility = View.VISIBLE

        val mainRotate = ObjectAnimator.ofFloat(binding.fabNewEntry, View.ROTATION, 0f, 90f)
        val scrimFade  = ObjectAnimator.ofFloat(binding.scrimFab, View.ALPHA, 0f, 1f)

        // Each FAB + its label share the same translation, so the label tracks
        // the FAB into its spread position (label is statically anchored just
        // under each FAB's collapsed position).
        val leftAnimators   = miniOpenAnimators(binding.fabYesterday, leftX, leftY) +
                              miniOpenAnimators(binding.labelYesterday, leftX, leftY)
        val topAnimators    = miniOpenAnimators(binding.fabToday, 0f, topY) +
                              miniOpenAnimators(binding.labelToday, 0f, topY)
        val rightAnimators  = miniOpenAnimators(binding.fabOtherDay, rightX, rightY) +
                              miniOpenAnimators(binding.labelOtherDay, rightX, rightY)

        fabAnimator = AnimatorSet().apply {
            duration = 420L
            interpolator = OvershootInterpolator(1.4f)
            playTogether(
                mainRotate, scrimFade,
                *leftAnimators.toTypedArray(),
                *topAnimators.toTypedArray(),
                *rightAnimators.toTypedArray()
            )
            // Main FAB rotation and scrim should use a smoother curve
            mainRotate.interpolator = AccelerateDecelerateInterpolator()
            scrimFade.interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }

    private fun closeFabMenu() {
        if (!fabMenuOpen) return
        fabMenuOpen = false
        fabAnimator?.cancel()

        val mainRotate = ObjectAnimator.ofFloat(binding.fabNewEntry, View.ROTATION, 90f, 0f)
        val scrimFade  = ObjectAnimator.ofFloat(binding.scrimFab, View.ALPHA, 1f, 0f)

        val leftAnimators   = miniCloseAnimators(binding.fabYesterday) +
                              miniCloseAnimators(binding.labelYesterday)
        val topAnimators    = miniCloseAnimators(binding.fabToday) +
                              miniCloseAnimators(binding.labelToday)
        val rightAnimators  = miniCloseAnimators(binding.fabOtherDay) +
                              miniCloseAnimators(binding.labelOtherDay)

        fabAnimator = AnimatorSet().apply {
            duration = 300L
            interpolator = AccelerateDecelerateInterpolator()
            playTogether(
                mainRotate, scrimFade,
                *leftAnimators.toTypedArray(),
                *topAnimators.toTypedArray(),
                *rightAnimators.toTypedArray()
            )
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    binding.scrimFab.visibility = View.GONE
                    listOf(
                        binding.fabYesterday, binding.fabToday, binding.fabOtherDay,
                        binding.labelYesterday, binding.labelToday, binding.labelOtherDay
                    ).forEach { it.visibility = View.GONE }
                }
            })
            start()
        }
    }

    /** Synchronously resets the FAB menu state — used when leaving the activity. */
    private fun resetFabMenuImmediate() {
        fabAnimator?.cancel()
        fabMenuOpen = false
        binding.fabNewEntry.rotation = 0f
        binding.scrimFab.alpha = 0f
        binding.scrimFab.visibility = View.GONE
        listOf(
            binding.fabYesterday, binding.fabToday, binding.fabOtherDay,
            binding.labelYesterday, binding.labelToday, binding.labelOtherDay
        ).forEach {
            it.translationX = 0f
            it.translationY = 0f
            it.scaleX = 0f
            it.scaleY = 0f
            it.alpha = 0f
            it.visibility = View.GONE
        }
    }

    private fun miniOpenAnimators(view: View, targetX: Float, targetY: Float): List<Animator> = listOf(
        ObjectAnimator.ofFloat(view, View.TRANSLATION_X, 0f, targetX),
        ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, 0f, targetY),
        ObjectAnimator.ofFloat(view, View.SCALE_X, 0f, 1f),
        ObjectAnimator.ofFloat(view, View.SCALE_Y, 0f, 1f),
        ObjectAnimator.ofFloat(view, View.ALPHA, 0f, 1f)
    )

    private fun miniCloseAnimators(view: View): List<Animator> = listOf(
        ObjectAnimator.ofFloat(view, View.TRANSLATION_X, view.translationX, 0f),
        ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, view.translationY, 0f),
        ObjectAnimator.ofFloat(view, View.SCALE_X, view.scaleX, 0f),
        ObjectAnimator.ofFloat(view, View.SCALE_Y, view.scaleY, 0f),
        ObjectAnimator.ofFloat(view, View.ALPHA, view.alpha, 0f)
    )

    private fun dp(v: Float): Float = v * resources.displayMetrics.density

    override fun onBackPressed() {
        if (fabMenuOpen) {
            closeFabMenu()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }
}
