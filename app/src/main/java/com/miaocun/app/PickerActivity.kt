package com.miaocun.app

import android.graphics.Bitmap
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.miaocun.app.core.Notifications
import com.miaocun.app.core.PickStore
import com.miaocun.app.douyin.Http
import com.miaocun.app.douyin.MediaItem
import com.miaocun.app.download.DownloadService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.TreeSet

class PickerActivity : AppCompatActivity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var items: List<MediaItem>
    private lateinit var grid: LinearLayout
    private lateinit var sub: TextView
    private lateinit var btnSave: Button
    private lateinit var btnAll: TextView
    private val selected = TreeSet<Int>()
    private var cellSize = 0
    private val thumbs = Semaphore(3)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_picker)
        NotificationManagerCompat.from(this).cancel(Notifications.ID_PICK)
        items = PickStore.load(this)
        if (items.isEmpty()) {
            Toast.makeText(this, "没有待选择的图片", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        grid = findViewById(R.id.pickerGrid)
        sub = findViewById(R.id.pickerSub)
        btnSave = findViewById(R.id.pickerSave)
        btnAll = findViewById(R.id.pickerSelectAll)
        val width = resources.displayMetrics.widthPixels
        cellSize = ((width - dp(32) - dp(16)) / 3).coerceAtLeast(dp(72))
        sub.text = "共 " + items.size + " 张"
        renderGrid()
        refreshSelection()
        btnSave.setOnClickListener { saveSelected() }
        btnAll.setOnClickListener { toggleAll() }
        findViewById<Button>(R.id.pickerCancel).setOnClickListener { finish() }
    }

    private fun renderGrid() {
        grid.removeAllViews()
        var row: LinearLayout? = null
        for ((index, item) in items.withIndex()) {
            if (index % 3 == 0) {
                row = LinearLayout(this)
                row!!.orientation = LinearLayout.HORIZONTAL
                row!!.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
                grid.addView(row)
            }
            row?.addView(buildCell(index, item))
        }
    }

    private fun buildCell(index: Int, item: MediaItem): View {
        val cell = FrameLayout(this)
        cell.tag = index
        cell.layoutParams = LinearLayout.LayoutParams(cellSize, cellSize).apply { rightMargin = dp(8) }
        cell.clipToOutline = true
        val radius = dp(12).toFloat()
        cell.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        val placeholder = GradientDrawable().apply {
            cornerRadius = radius
            setColor(ContextCompat.getColor(this@PickerActivity, R.color.card2))
        }
        cell.background = placeholder
        val image = ImageView(this)
        image.scaleType = ImageView.ScaleType.CENTER_CROP
        image.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        cell.addView(image)
        val badge = TextView(this)
        badge.gravity = Gravity.CENTER
        badge.textSize = 12f
        badge.setTextColor(-1)
        badge.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(ContextCompat.getColor(this@PickerActivity, R.color.accent))
        }
        badge.layoutParams = FrameLayout.LayoutParams(dp(24), dp(24), Gravity.END or Gravity.TOP)
        badge.visibility = View.GONE
        cell.addView(badge)
        cell.setOnClickListener { toggle(index) }
        loadThumb(image, item)
        return cell
    }

    private fun loadThumb(view: ImageView, item: MediaItem) {
        scope.launch {
            val bitmap = runCatching {
                thumbs.withPermit {
                    withContext(Dispatchers.IO) { decodeThumb(item.url, cellSize) }
                }
            }.getOrNull()
            if (bitmap != null && !isDestroyed) {
                view.setImageBitmap(bitmap)
            }
        }
    }

    private fun decodeThumb(url: String, target: Int): Bitmap? {
        val bytes = Http.getBytes(url)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > target || bounds.outHeight / sample > target) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun toggle(index: Int) {
        if (!selected.add(index)) selected.remove(index)
        refreshSelection()
    }

    private fun toggleAll() {
        if (selected.size == items.size) {
            selected.clear()
        } else {
            selected.clear()
            for (i in items.indices) selected.add(i)
        }
        refreshSelection()
    }

    private fun refreshSelection() {
        val order = selected.toList()
        for (r in 0 until grid.childCount) {
            val row = grid.getChildAt(r)
            if (row !is LinearLayout) continue
            for (c in 0 until row.childCount) {
                val cell = row.getChildAt(c)
                val index = cell.tag as? Int ?: continue
                val rank = order.indexOf(index)
                val badge = (cell as ViewGroup).getChildAt(1) as? TextView
                if (rank >= 0) {
                    badge?.visibility = View.VISIBLE
                    badge?.text = (rank + 1).toString()
                } else {
                    badge?.visibility = View.GONE
                }
                cell.foreground = if (rank >= 0) selectionBorder() else null
            }
        }
        btnSave.isEnabled = selected.isNotEmpty()
        btnSave.text = if (selected.isEmpty()) "保存所选" else "保存所选 (" + selected.size + ")"
        btnAll.text = if (selected.size == items.size) "取消全选" else "全选"
    }

    private fun selectionBorder(): GradientDrawable = GradientDrawable().apply {
        setColor(0x00000000)
        setStroke(dp(3), ContextCompat.getColor(this@PickerActivity, R.color.accent))
    }

    private fun saveSelected() {
        if (selected.isEmpty()) return
        val urls = ArrayList<String>()
        for (i in selected) urls.add(items[i].url)
        val title = items.firstOrNull()?.title.orEmpty()
        PickStore.clear(this)
        DownloadService.startSelected(this, urls, title)
        finish()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
}

