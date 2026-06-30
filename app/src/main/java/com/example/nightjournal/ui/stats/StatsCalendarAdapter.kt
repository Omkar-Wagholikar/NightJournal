package com.example.nightjournal.ui.stats

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.nightjournal.R
import java.time.LocalDate

class StatsCalendarAdapter(
    private var days: List<LocalDate?>,
    private var activeDates: Set<String>,
    private var highlightColor: Int
) : RecyclerView.Adapter<StatsCalendarAdapter.DayVH>() {

    private val today = LocalDate.now()

    inner class DayVH(view: View) : RecyclerView.ViewHolder(view) {
        val flTile: FrameLayout = view.findViewById(R.id.fl_day_tile)
        val vTileBg: View       = view.findViewById(R.id.v_tile_bg)
        val vTodayRing: View    = view.findViewById(R.id.v_today_ring)
        val tvNumber: TextView  = view.findViewById(R.id.tv_day_number)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DayVH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_calendar_day, parent, false)
        return DayVH(view)
    }

    override fun onBindViewHolder(holder: DayVH, position: Int) {
        val date = days[position]
        val context = holder.itemView.context

        if (date == null) {
            holder.flTile.visibility = View.INVISIBLE
            return
        }

        holder.flTile.visibility = View.VISIBLE
        holder.tvNumber.text = date.dayOfMonth.toString()

        val isToday = date == today
        holder.vTodayRing.visibility = if (isToday) View.VISIBLE else View.GONE

        val density = context.resources.displayMetrics.density
        val cornerPx = 12f * density

        if (activeDates.contains(date.toString())) {
            val fillColor = Color.argb(
                180,
                Color.red(highlightColor),
                Color.green(highlightColor),
                Color.blue(highlightColor)
            )
            holder.vTileBg.background = tileBg(fillColor, cornerPx)
            holder.tvNumber.setTextColor(Color.WHITE)
        } else if (isToday) {
            // Today (not active) — vibrant accent_dim tile so today pops
            holder.vTileBg.background = tileBg(
                ContextCompat.getColor(context, R.color.accent_dim), cornerPx
            )
            holder.tvNumber.setTextColor(ContextCompat.getColor(context, R.color.accent_glow))
        } else {
            val tv = TypedValue()
            context.theme.resolveAttribute(R.attr.bgSurface, tv, true)
            holder.vTileBg.background = tileBg(tv.data, cornerPx)
            holder.tvNumber.setTextColor(ContextCompat.getColor(context, R.color.text_hint))
        }
    }

    override fun getItemCount() = days.size

    fun update(newDays: List<LocalDate?>, newActiveDates: Set<String>, newHighlightColor: Int) {
        days = newDays
        activeDates = newActiveDates
        highlightColor = newHighlightColor
        notifyDataSetChanged()
    }

    private fun tileBg(color: Int, cornerPx: Float) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = cornerPx
        setColor(color)
    }
}
