package com.lingnan.timetable.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.lingnan.timetable.R
import com.lingnan.timetable.model.Exam

class ExamAdapter : ListAdapter<Exam, ExamAdapter.ExamViewHolder>(DIFF) {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ExamViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_exam, parent, false)
        return ExamViewHolder(view)
    }

    override fun onBindViewHolder(holder: ExamViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class ExamViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val tvName: TextView = view.findViewById(R.id.tv_exam_name)
        private val tvPlace: TextView = view.findViewById(R.id.tv_exam_place)
        private val tvTime: TextView = view.findViewById(R.id.tv_exam_time)
        private val tvMeta: TextView = view.findViewById(R.id.tv_exam_meta)
        private val tvKind: TextView = view.findViewById(R.id.tv_exam_kind)

        fun bind(exam: Exam) {
            tvName.text = exam.name.ifBlank { "未命名考试" }
            tvPlace.text = if (exam.place.isBlank()) "考试地点待学校公布" else exam.place
            tvTime.text = if (exam.time.isBlank()) "考试时间待学校公布" else exam.time
            val meta = buildList {
                if (exam.teacher.isNotBlank()) add("监考教师：${exam.teacher}")
                if (exam.seat.isNotBlank()) add("座位：${exam.seat}")
            }
            tvMeta.text = meta.joinToString(" · ")
            tvMeta.visibility = if (meta.isEmpty()) View.GONE else View.VISIBLE
            tvKind.text = exam.kind
            tvKind.visibility = if (exam.kind.isBlank()) View.GONE else View.VISIBLE
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<Exam>() {
            override fun areItemsTheSame(oldItem: Exam, newItem: Exam): Boolean =
                oldItem.name == newItem.name && oldItem.time == newItem.time && oldItem.place == newItem.place

            override fun areContentsTheSame(oldItem: Exam, newItem: Exam): Boolean =
                oldItem == newItem
        }
    }
}
