package com.lingnan.timetable.ui

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.lingnan.timetable.AppRepository
import com.lingnan.timetable.R
import com.lingnan.timetable.TimetableApp
import com.lingnan.timetable.core.AcademicTerm
import com.lingnan.timetable.export.XlsxExporter
import com.lingnan.timetable.model.GradeReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class GradesFragment : Fragment() {
    private lateinit var repo: AppRepository
    private lateinit var currentTerm: AcademicTerm
    private var report: GradeReport? = null
    private var loading = false
    private var exportReport: GradeReport? = null
    private val gradeAdapter = GradeAdapter()

    private lateinit var tvSubtitle: TextView
    private lateinit var btnExport: MaterialButton
    private lateinit var btnRefresh: View
    private lateinit var btnTerm: MaterialButton
    private lateinit var tvUpdated: TextView
    private lateinit var progress: ProgressBar
    private lateinit var tvAvg: TextView
    private lateinit var tvGpa: TextView
    private lateinit var tvCredits: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var recycler: RecyclerView

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument(XLSX_MIME),
    ) { uri: Uri? ->
        val toExport = exportReport
        exportReport = null
        if (uri == null || toExport == null) return@registerForActivityResult
        val appContext = context?.applicationContext ?: return@registerForActivityResult
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.openOutputStream(uri)?.use { stream ->
                        XlsxExporter.writeGrades(stream, toExport)
                    } ?: error("无法打开导出文件")
                }.isSuccess
            }
            if (isAdded) {
                Toast.makeText(
                    appContext,
                    if (ok) "成绩表已导出到所选位置" else "导出失败，请检查存储位置后重试",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_grades, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        repo = (requireActivity().application as TimetableApp).repository
        currentTerm = repo.getTerm("grades")
        tvSubtitle = view.findViewById(R.id.tv_grades_subtitle)
        btnExport = view.findViewById(R.id.btn_export_grades)
        btnRefresh = view.findViewById(R.id.btn_refresh_grades)
        btnTerm = view.findViewById(R.id.btn_term_grades)
        tvUpdated = view.findViewById(R.id.tv_grades_updated)
        progress = view.findViewById(R.id.progress_grades)
        tvAvg = view.findViewById(R.id.tv_grade_avg)
        tvGpa = view.findViewById(R.id.tv_grade_gpa)
        tvCredits = view.findViewById(R.id.tv_grade_credits)
        tvEmpty = view.findViewById(R.id.tv_grades_empty)
        recycler = view.findViewById(R.id.recycler_grades)
        recycler.layoutManager = LinearLayoutManager(requireContext())
        recycler.adapter = gradeAdapter

        btnRefresh.setOnClickListener { fetch() }
        btnExport.setOnClickListener { exportCurrentReport() }
        btnTerm.setOnClickListener {
            chooseTerm(requireContext(), currentTerm) { newTerm ->
                if (newTerm != currentTerm) {
                    currentTerm = newTerm
                    repo.setTerm("grades", newTerm)
                    report = null
                    renderCached()
                    if (report == null) fetch()
                }
            }
        }

        renderCached()
        if (report == null) fetch()
    }

    private fun renderCached() {
        report = repo.cachedGrades(currentTerm.year, currentTerm.term)
        render()
    }

    private fun fetch() {
        if (loading) return
        loading = true
        setLoading(true)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val result = repo.refreshGrades(currentTerm.year, currentTerm.term)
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
        btnExport.isEnabled = !value && report?.items?.isNotEmpty() == true
    }

    private fun render() {
        btnTerm.text = currentTerm.label
        val data = report
        if (data == null) {
            gradeAdapter.submitList(emptyList())
            recycler.visibility = View.GONE
            tvEmpty.visibility = View.VISIBLE
            tvEmpty.text = "点击右上角刷新查询本学期成绩"
            tvAvg.text = "—"
            tvGpa.text = "—"
            tvCredits.text = "—"
            tvUpdated.text = ""
            tvSubtitle.text = "查询本人课程成绩"
            btnExport.isEnabled = false
            return
        }
        gradeAdapter.submitList(data.items)
        tvAvg.text = formatTwoDecimals(data.summary.weightedScore)
        tvGpa.text = formatTwoDecimals(data.summary.weightedGradePoint)
        tvCredits.text = formatPlainNumber(data.summary.totalCredits)
        tvUpdated.text = if (data.generatedAt.isNotBlank()) {
            "更新于 ${data.generatedAt.take(16).replace('T', ' ')}"
        } else {
            ""
        }
        tvSubtitle.text = if (data.items.isNotEmpty()) {
            "${data.termLabel.ifBlank { currentTerm.label }} · 共 ${data.items.size} 门课程"
        } else {
            "查询本人课程成绩"
        }
        if (data.items.isEmpty()) {
            recycler.visibility = View.GONE
            tvEmpty.visibility = View.VISIBLE
            tvEmpty.text = "该学期暂无成绩记录\n如果学校刚发布成绩，请稍后再刷新。"
        } else {
            recycler.visibility = View.VISIBLE
            tvEmpty.visibility = View.GONE
        }
        btnExport.isEnabled = data.items.isNotEmpty() && !loading
    }

    private fun exportCurrentReport() {
        val data = report
        if (data == null || data.items.isEmpty()) {
            toast("还没有可导出的成绩，请先刷新。")
            return
        }
        exportReport = data
        exportLauncher.launch("成绩_${currentTerm.year}_${currentTerm.term}.xlsx")
    }
}
