package com.example.nightjournal.ui.home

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
import com.example.nightjournal.utils.MoodUtils
import java.time.LocalDate

class CalendarAdapter(
    private var days: List<LocalDate?>,
    private var moodMap: Map<String, String>,
    private val onDayClick: (LocalDate) -> Unit
) : RecyclerView.Adapter<CalendarAdapter.DayViewHolder>() {

    private val today = LocalDate.now()

    inner class DayViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val flTile: FrameLayout = itemView.findViewById(R.id.fl_day_tile)
        val vTileBg: View       = itemView.findViewById(R.id.v_tile_bg)
        val vTodayRing: View    = itemView.findViewById(R.id.v_today_ring)
        val tvNumber: TextView  = itemView.findViewById(R.id.tv_day_number)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DayViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_calendar_day, parent, false)
        return DayViewHolder(view)
    }

    override fun onBindViewHolder(holder: DayViewHolder, position: Int) {
        val date = days[position]
        val context = holder.itemView.context

        if (date == null) {
            holder.flTile.visibility = View.INVISIBLE
            holder.itemView.isClickable = false
            return
        }

        holder.flTile.visibility = View.VISIBLE
        holder.itemView.isClickable = true
        holder.tvNumber.text = date.dayOfMonth.toString()

        val isToday = date == today
        holder.vTodayRing.visibility = if (isToday) View.VISIBLE else View.GONE

        val density = context.resources.displayMetrics.density
        val cornerPx = 12f * density

        val moodName = moodMap[date.toString()]
        if (moodName != null) {
            val style = MoodUtils.getStyle(context, MoodUtils.fromName(moodName))
            holder.vTileBg.background = tileBg(style.bgColor, cornerPx)
            holder.tvNumber.setTextColor(style.dotColor)
        } else if (isToday) {
            // No mood but today — vibrant accent_dim tile so today pops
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

        holder.itemView.setOnClickListener { onDayClick(date) }
    }

    override fun getItemCount() = days.size

    fun update(newDays: List<LocalDate?>, newMoodMap: Map<String, String>) {
        days = newDays
        moodMap = newMoodMap
        notifyDataSetChanged()
    }

    private fun tileBg(color: Int, cornerPx: Float) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = cornerPx
        setColor(color)
    }
}
