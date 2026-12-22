package com.lingnan.timetable.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.lingnan.timetable.R
import com.lingnan.timetable.model.Grade

class GradeAdapter : ListAdapter<Grade, GradeAdapter.GradeViewHolder>(DIFF) {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GradeViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_grade, parent, false)
        return GradeViewHolder(view)
    }

    override fun onBindViewHolder(holder: GradeViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class GradeViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val tvName: TextView = view.findViewById(R.id.tv_grade_name)
        private val tvMeta: TextView = view.findViewById(R.id.tv_grade_meta)
        private val tvDetail: TextView = view.findViewById(R.id.tv_grade_detail)
        private val tvScore: TextView = view.findViewById(R.id.tv_grade_score)
        private val tvPoint: TextView = view.findViewById(R.id.tv_grade_point)

        fun bind(grade: Grade) {
            tvName.text = grade.name.ifBlank { "未命名课程" }
            val meta = buildList {
                if (grade.courseType.isNotBlank()) add(grade.courseType)
                if (grade.credits.isNotBlank()) add("${grade.credits} 学分")
                if (grade.teacher.isNotBlank()) add(grade.teacher)
            }
            tvMeta.text = meta.joinToString(" · ")
            tvMeta.visibility = if (meta.isEmpty()) View.GONE else View.VISIBLE

            val detail = buildList {
                if (grade.courseCode.isNotBlank()) add("课程号 ${grade.courseCode}")
                if (grade.examType.isNotBlank()) add(grade.examType)
            }
            tvDetail.text = detail.joinToString(" · ")
            tvDetail.visibility = if (detail.isEmpty()) View.GONE else View.VISIBLE

            tvScore.text = grade.score.ifBlank {
                grade.numericScore?.let { formatPlainNumber(it) } ?: "—"
            }
            val point = grade.gradePoint.ifBlank {
                grade.numericGradePoint?.let { "绩点 ${formatTwoDecimals(it)}" }.orEmpty()
            }
            tvPoint.text = point
            tvPoint.visibility = if (point.isBlank()) View.GONE else View.VISIBLE
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<Grade>() {
            override fun areItemsTheSame(oldItem: Grade, newItem: Grade): Boolean =
                oldItem.courseCode == newItem.courseCode && oldItem.name == newItem.name &&
                    oldItem.teacher == newItem.teacher

            override fun areContentsTheSame(oldItem: Grade, newItem: Grade): Boolean =
                oldItem == newItem
        }
    }
}
