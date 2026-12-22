package com.lingnan.timetable.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.lingnan.timetable.AppRepository
import com.lingnan.timetable.R
import com.lingnan.timetable.TimetableApp
import com.lingnan.timetable.core.AcademicTerm
import com.lingnan.timetable.model.ExamReport
import kotlinx.coroutines.launch

class ExamsFragment : Fragment() {
    private lateinit var repo: AppRepository
    private lateinit var currentTerm: AcademicTerm
    private var report: ExamReport? = null
    private var loading = false
    private val examAdapter = ExamAdapter()

    private lateinit var btnRefresh: View
    private lateinit var btnTerm: MaterialButton
    private lateinit var tvCount: TextView
    private lateinit var progress: ProgressBar
    private lateinit var tvEmpty: TextView
    private lateinit var recycler: RecyclerView

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_exams, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        repo = (requireActivity().application as TimetableApp).repository
        currentTerm = repo.getTerm("exams")
        btnRefresh = view.findViewById(R.id.btn_refresh_exams)
        btnTerm = view.findViewById(R.id.btn_term_exams)
        tvCount = view.findViewById(R.id.tv_exams_count)
        progress = view.findViewById(R.id.progress_exams)
        tvEmpty = view.findViewById(R.id.tv_exams_empty)
        recycler = view.findViewById(R.id.recycler_exams)
        recycler.layoutManager = LinearLayoutManager(requireContext())
        recycler.adapter = examAdapter

        btnRefresh.setOnClickListener { fetch() }
        btnTerm.setOnClickListener {
            chooseTerm(requireContext(), currentTerm) { newTerm ->
                if (newTerm != currentTerm) {
                    currentTerm = newTerm
                    repo.setTerm("exams", newTerm)
                    report = null
                    renderCached()
                    if (report == null) fetch()
                }
            }
        }

        renderCached()
        UiMotion.stagger(view, initialDelay = 30L, step = 60L)
        if (report == null) fetch()
    }

    private fun renderCached() {
        report = repo.cachedExams(currentTerm.year, currentTerm.term)
        render()
    }

    private fun fetch() {
        if (loading) return
        loading = true
        setLoading(true)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val result = repo.refreshExams(currentTerm.year, currentTerm.term)
                result.onSuccess { fresh ->
                    report = fresh
                    render()
                }.onFailure { error ->
                    if (report == null) render()
                    showError(error)
                }
            } finally {
                loading = false
                if (view != null) setLoading(false)
            }
        }
    }

    private fun setLoading(value: Boolean) {
        progress.visibility = if (value) View.VISIBLE else View.GONE
        btnRefresh.isEnabled = !value
        btnRefresh.alpha = if (value) 0.5f else 1f
        btnTerm.isEnabled = !value
    }

    private fun render() {
        btnTerm.text = currentTerm.label
        val data = report
        if (data == null) {
            examAdapter.submitList(emptyList())
            recycler.visibility = View.GONE
            tvEmpty.visibility = View.VISIBLE
            tvEmpty.text = "还没有考试安排数据\n点击右上角刷新查询本学期考试。"
            tvCount.text = ""
            return
        }
        examAdapter.submitList(data.items)
        tvCount.text = if (data.items.isEmpty()) "暂无考试" else "共 ${data.items.size} 场"
        if (data.items.isEmpty()) {
            recycler.visibility = View.GONE
            tvEmpty.visibility = View.VISIBLE
            tvEmpty.text = "该学期暂无考试安排\n如果学校刚发布，请稍后再刷新。"
        } else {
            recycler.visibility = View.VISIBLE
            tvEmpty.visibility = View.GONE
        }
    }
}
