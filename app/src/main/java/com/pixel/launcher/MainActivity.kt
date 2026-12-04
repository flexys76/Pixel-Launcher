package com.pixel.launcher

import android.app.Activity
import android.content.*
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*

data class AppEntry(val label: String, val pkg: String, val intent: Intent, val icon: Drawable)

class MainActivity : Activity() {
    private lateinit var home: FrameLayout
    private lateinit var drawer: LinearLayout
    private lateinit var grid: GridView
    private lateinit var homeGrid: GridView
    private lateinit var homeHint: TextView
    private lateinit var dock: LinearLayout
    private lateinit var pill: LinearLayout
    private lateinit var pillG: TextView
    private lateinit var pillText: TextView
    private lateinit var themeBtn: TextView
    private lateinit var searchBox: EditText
    private lateinit var adapter: AppAdapter
    private lateinit var homeAdapter: AppAdapter
    private lateinit var font: Typeface
    private lateinit var prefs: SharedPreferences
    private lateinit var gestures: GestureDetector
    private var all = listOf<AppEntry>()
    private var shown = listOf<AppEntry>()
    private var homePkgs = mutableListOf<String>()
    private var drawerOpen = false
    private var themeMode = 0 // 0 otomatik, 1 açık, 2 koyu

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun cols() = (resources.configuration.screenWidthDp / 96).coerceIn(4, 10)

    private fun isDark() = when (themeMode) {
        1 -> false
        2 -> true
        else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    private fun loadFont(): Typeface {
        val id = resources.getIdentifier("google_sans", "font", packageName)
        if (id != 0) try { return resources.getFont(id) } catch (_: Exception) {}
        return Typeface.create("google-sans", Typeface.NORMAL)
    }

    private val pkgReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { loadApps() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("pixel", MODE_PRIVATE)
        themeMode = prefs.getInt("theme", 0)
        homePkgs = (prefs.getString("home", "") ?: "").split(",").filter { it.isNotBlank() }.toMutableList()
        font = loadFont()

        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION

        val root = FrameLayout(this)
        setContentView(root)
        root.setOnApplyWindowInsetsListener { v, ins ->
            v.setPadding(0, ins.systemWindowInsetTop, 0, ins.systemWindowInsetBottom)
            ins
        }

        gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onFling(a: MotionEvent?, b: MotionEvent, vx: Float, vy: Float): Boolean {
                if (vy < -700) { openDrawer(); return true }
                return false
            }
        })

        home = buildHome()
        root.addView(home, FrameLayout.LayoutParams(-1, -1))
        drawer = buildDrawer()
        root.addView(drawer, FrameLayout.LayoutParams(-1, -1))
        drawer.visibility = View.GONE

        home.setOnTouchListener { _, e -> gestures.onTouchEvent(e) }

        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        registerReceiver(pkgReceiver, f)
        loadApps()
        applyTheme()
    }

    override fun onDestroy() {
        unregisterReceiver(pkgReceiver)
        super.onDestroy()
    }

    private fun buildHome(): FrameLayout {
        val h = FrameLayout(this)

        val clockBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val clock = TextClock(this).apply {
            format12Hour = "h:mm"
            format24Hour = "HH:mm"
            textSize = 72f
            setTextColor(Color.WHITE)
            typeface = if (Build.VERSION.SDK_INT >= 28) Typeface.create(font, 300, false) else font
            setShadowLayer(8f, 0f, 2f, 0x66000000)
        }
        val date = TextClock(this).apply {
            format12Hour = "EEEE, d MMMM"
            format24Hour = "EEEE, d MMMM"
            textSize = 18f
            setTextColor(Color.WHITE)
            typeface = font
            setShadowLayer(6f, 0f, 1f, 0x66000000)
        }
        clockBox.addView(clock)
        clockBox.addView(date)
        h.addView(clockBox, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            setMargins(dp(40), dp(56), 0, 0)
        })

        homeGrid = GridView(this).apply {
            numColumns = cols()
            verticalSpacing = dp(12)
            selector = ColorDrawable(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = false
            setOnTouchListener { _, e ->
                gestures.onTouchEvent(e)
                false
            }
        }
        homeAdapter = AppAdapter({ homeItems() }, true)
        homeGrid.adapter = homeAdapter
        homeGrid.setOnItemClickListener { _, _, pos, _ ->
            homeItems().getOrNull(pos)?.let { launch(it) }
        }
        homeGrid.setOnItemLongClickListener { _, view, pos, _ ->
            homeItems().getOrNull(pos)?.let { showMenu(view, it, true) }
            true
        }
        h.addView(homeGrid, FrameLayout.LayoutParams(-1, -1).apply {
            setMargins(dp(40), dp(200), dp(40), dp(190))
        })

        homeHint = TextView(this).apply {
            text = "Uygulama eklemek için çekmecede\nbir uygulamaya uzun bas"
            textSize = 14f
            typeface = font
            setTextColor(0xCCFFFFFF.toInt())
            gravity = Gravity.CENTER
            setShadowLayer(4f, 0f, 1f, 0x66000000)
        }
        h.addView(homeHint, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        themeBtn = TextView(this).apply {
            textSize = 22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x55000000)
            }
            setOnClickListener {
                themeMode = (themeMode + 1) % 3
                prefs.edit().putInt("theme", themeMode).apply()
                applyTheme()
            }
        }
        h.addView(themeBtn, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.END).apply {
            setMargins(0, dp(56), dp(40), 0)
        })

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        dock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        bottom.addView(dock, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(16) })

        pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), 0, dp(20), 0)
            setOnClickListener {
                try {
                    startActivity(Intent(Intent.ACTION_WEB_SEARCH).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {
                    openDrawer()
                }
            }
        }
        pillG = TextView(this).apply {
            text = "G"
            textSize = 24f
            setTypeface(font, Typeface.BOLD)
            setTextColor(0xFF4285F4.toInt())
        }
        pillText = TextView(this).apply {
            text = "Ara"
            textSize = 16f
            typeface = font
            setPadding(dp(16), 0, 0, 0)
        }
        pill.addView(pillG)
        pill.addView(pillText)
        bottom.addView(pill, LinearLayout.LayoutParams(
            dp(420).coerceAtMost(resources.displayMetrics.widthPixels - dp(48)), dp(56)
        ).apply { bottomMargin = dp(24) })

        h.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        return h
    }

    private fun buildDrawer(): LinearLayout {
        val d = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(48), dp(24), 0)
            isClickable = true
        }
        searchBox = EditText(this).apply {
            hint = "Uygulamalarda ara"
            typeface = font
            setSingleLine()
            setPadding(dp(24), 0, dp(24), 0)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { filter(s.toString()) }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        d.addView(searchBox, LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(16) })

        grid = GridView(this).apply {
            numColumns = cols()
            verticalSpacing = dp(12)
            selector = ColorDrawable(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = false
        }
        adapter = AppAdapter({ shown }, false)
        grid.adapter = adapter
        grid.setOnItemClickListener { _, _, pos, _ -> launch(shown[pos]) }
        grid.setOnItemLongClickListener { _, view, pos, _ ->
            showMenu(view, shown[pos], false)
            true
        }
        d.addView(grid, LinearLayout.LayoutParams(-1, -1))
        return d
    }

    private fun rounded(color: Int, r: Int) = GradientDrawable().apply {
        cornerRadius = dp(r).toFloat()
        setColor(color)
    }

    private fun applyTheme() {
        val dark = isDark()
        drawer.background = GradientDrawable().apply {
            setColor(if (dark) 0xF2202124.toInt() else 0xF2F8F9FA.toInt())
        }
        searchBox.background = rounded(if (dark) 0xFF3C4043.toInt() else 0xFFE8EAED.toInt(), 28)
        searchBox.setTextColor(if (dark) Color.WHITE else 0xFF202124.toInt())
        searchBox.setHintTextColor(if (dark) 0xFF9AA0A6.toInt() else 0xFF5F6368.toInt())
        pill.background = rounded(if (dark) 0xF2303134.toInt() else 0xF2FFFFFF.toInt(), 28)
        pillText.setTextColor(if (dark) 0xFFBDC1C6.toInt() else 0xFF5F6368.toInt())
        dock.background = rounded(if (dark) 0x66000000 else 0x66FFFFFF, 32)
        themeBtn.text = when (themeMode) { 1 -> "☀"; 2 -> "☾"; else -> "◐" }
        adapter.notifyDataSetChanged()
    }

    private fun homeItems() = homePkgs.mapNotNull { p -> all.firstOrNull { it.pkg == p } }

    private fun saveHome() {
        prefs.edit().putString("home", homePkgs.joinToString(",")).apply()
    }

    private fun refreshHome() {
        homeAdapter.notifyDataSetChanged()
        homeHint.visibility = if (homePkgs.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun addToHome(a: AppEntry) {
        if (a.pkg in homePkgs) {
            Toast.makeText(this, "Zaten ana ekranda", Toast.LENGTH_SHORT).show()
            return
        }
        homePkgs.add(a.pkg)
        saveHome()
        refreshHome()
        Toast.makeText(this, "Ana ekrana eklendi", Toast.LENGTH_SHORT).show()
        closeDrawer()
    }

    private fun showMenu(anchor: View, a: AppEntry, fromHome: Boolean) {
        val m = PopupMenu(this, anchor)
        if (fromHome) m.menu.add(0, 1, 0, "Ana ekrandan çıkar")
        else m.menu.add(0, 0, 0, "Ana ekrana ekle")
        m.menu.add(0, 2, 1, "Uygulama bilgisi")
        m.menu.add(0, 3, 2, "Kaldır")
        m.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                0 -> addToHome(a)
                1 -> {
                    homePkgs.remove(a.pkg)
                    saveHome()
                    refreshHome()
                }
                2 -> try {
                    startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } catch (_: Exception) {}
                3 -> try {
                    startActivity(
                        Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } catch (_: Exception) {}
            }
            true
        }
        m.show()
    }

    private fun loadApps() {
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        all = packageManager.queryIntentActivities(q, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map {
                val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClassName(it.activityInfo.packageName, it.activityInfo.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                AppEntry(it.loadLabel(packageManager).toString(), it.activityInfo.packageName, i, it.loadIcon(packageManager))
            }
            .sortedBy { it.label.lowercase() }
        if (all.isNotEmpty()) {
            val installed = all.map { it.pkg }.toSet()
            if (homePkgs.retainAll(installed)) saveHome()
        }
        filter(if (::searchBox.isInitialized) searchBox.text.toString() else "")
        buildDock()
        refreshHome()
    }

    private fun filter(q: String) {
        shown = if (q.isBlank()) all else all.filter { it.label.contains(q, ignoreCase = true) }
        if (::adapter.isInitialized) adapter.notifyDataSetChanged()
    }

    private fun buildDock() {
        dock.removeAllViews()
        val preferred = listOf(
            "com.google.android.dialer", "com.google.android.apps.messaging", "com.android.chrome",
            "com.google.android.GoogleCamera", "com.google.android.apps.photos"
        )
        val picks = preferred.mapNotNull { p -> all.firstOrNull { it.pkg == p } }.toMutableList()
        for (a in all) {
            if (picks.size >= 5) break
            if (a !in picks) picks.add(a)
        }
        for (a in picks.take(5)) {
            val iv = ImageView(this).apply {
                setImageDrawable(a.icon)
                setOnClickListener { launch(a) }
            }
            dock.addView(iv, LinearLayout.LayoutParams(dp(60), dp(60)).apply {
                setMargins(dp(10), 0, dp(10), 0)
            })
        }
    }

    private fun launch(a: AppEntry) {
        try { startActivity(a.intent) } catch (_: Exception) {}
        closeDrawer()
    }

    private fun openDrawer() {
        if (drawerOpen) return
        drawerOpen = true
        drawer.visibility = View.VISIBLE
        drawer.translationY = resources.displayMetrics.heightPixels.toFloat()
        drawer.animate().translationY(0f).setDuration(250).start()
    }

    private fun closeDrawer() {
        if (!drawerOpen) return
        drawerOpen = false
        searchBox.setText("")
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(searchBox.windowToken, 0)
        drawer.animate().translationY(resources.displayMetrics.heightPixels.toFloat()).setDuration(220)
            .withEndAction { drawer.visibility = View.GONE }.start()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        closeDrawer()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (drawerOpen) closeDrawer()
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        grid.numColumns = cols()
        homeGrid.numColumns = cols()
        applyTheme()
    }

    inner class AppAdapter(private val items: () -> List<AppEntry>, private val onHome: Boolean) : BaseAdapter() {
        override fun getCount() = items().size
        override fun getItem(p: Int) = items()[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(p: Int, cv: View?, parent: ViewGroup?): View {
            val a = items()[p]
            val v = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(4), dp(8), dp(4), dp(8))
            }
            v.addView(
                ImageView(this@MainActivity).apply { setImageDrawable(a.icon) },
                LinearLayout.LayoutParams(dp(56), dp(56))
            )
            v.addView(TextView(this@MainActivity).apply {
                text = a.label
                typeface = font
                textSize = 12f
                maxLines = 1
                if (onHome) {
                    setTextColor(Color.WHITE)
                    setShadowLayer(4f, 0f, 1f, 0x66000000)
                } else {
                    setTextColor(if (isDark()) Color.WHITE else 0xFF202124.toInt())
                }
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, 0)
            })
            return v
        }
    }
}
