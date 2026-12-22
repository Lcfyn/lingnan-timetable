package com.lingnan.timetable.ui

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.lingnan.timetable.AppRepository
import com.lingnan.timetable.R
import com.lingnan.timetable.TimetableApp
import com.lingnan.timetable.core.AcademicTerm
import com.lingnan.timetable.core.TranscriptDocument
import com.lingnan.timetable.export.XlsxExporter
import com.lingnan.timetable.model.GradeReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import java.util.Locale

class GradesFragment : Fragment() {
    private lateinit var repo: AppRepository
    private lateinit var currentTerm: AcademicTerm
    private var report: GradeReport? = null
    private var loading = false
    private var transcriptLoading = false
    private var exportReport: GradeReport? = null
    private var pendingTranscript: TranscriptDocument? = null
    private val gradeAdapter = GradeAdapter()

    private lateinit var tvSubtitle: TextView
    private lateinit var btnExport: MaterialButton
    private lateinit var btnTranscript: MaterialButton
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

    private val saveTranscriptLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri: Uri? ->
        val toSave = pendingTranscript
        pendingTranscript = null
        if (uri == null || toSave == null) return@registerForActivityResult
        val appContext = context?.applicationContext ?: return@registerForActivityResult
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(toSave.bytes)
                        stream.flush()
                    } ?: error("无法打开成绩单文件")
                }.isSuccess
            }
            if (isAdded) {
                Toast.makeText(
                    appContext,
                    if (ok) "成绩单 PDF 已保存到所选位置" else "保存失败，请检查存储位置后重试",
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
        btnTranscript = view.findViewById(R.id.btn_transcript_grades)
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
        btnTranscript.setOnClickListener { generateTranscript() }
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
        UiMotion.stagger(view, initialDelay = 30L, step = 55L)
        if (report == null) fetch()
    }

    private fun renderCached() {
        report = repo.cachedGrades(currentTerm.year, currentTerm.term)
        render()
    }

    private fun fetch() {
        if (loading) return
        loading = true
        updateActions()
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
                if (view != null) updateActions()
            }
        }
    }

    private fun updateActions() {
        val busy = loading || transcriptLoading
        progress.visibility = if (busy) View.VISIBLE else View.GONE
        btnRefresh.isEnabled = !busy
        btnRefresh.alpha = if (busy) 0.5f else 1f
        btnTerm.isEnabled = !busy
        btnTerm.alpha = if (busy) 0.5f else 1f
        btnExport.isEnabled = !busy && report?.items?.isNotEmpty() == true
        btnTranscript.isEnabled = !busy
        btnTranscript.alpha = if (busy) 0.5f else 1f
        btnTranscript.text = if (transcriptLoading) "正在生成成绩单…" else "学生成绩总表打印"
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
            updateActions()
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
        updateActions()
    }

    private fun generateTranscript() {
        if (loading || transcriptLoading) return
        transcriptLoading = true
        updateActions()
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val result = repo.fetchTranscript()
                result.onSuccess { document ->
                    if (isAdded && view != null) showTranscriptReady(document)
                }.onFailure { error ->
                    if (isAdded && view != null) showError(error)
                }
            } finally {
                transcriptLoading = false
                if (view != null) updateActions()
            }
        }
    }

    private fun showTranscriptReady(document: TranscriptDocument) {
        if (!isAdded) return
        val sizeText = if (document.sizeBytes >= 1024 * 1024) {
            String.format(Locale.US, "%.1f MB", document.sizeBytes / 1024.0 / 1024.0)
        } else {
            String.format(Locale.US, "%.0f KB", maxOf(1.0, document.sizeBytes / 1024.0))
        }
        val message = buildString {
            append("已从教务系统「学生信息查询 → 学生成绩总表打印」获取官方 PDF 成绩单。\n\n")
            append("成绩单格式：").append(document.formatLabel).append('\n')
            append("文件大小：").append(sizeText).append("\n\n")
            append("可直接调用系统打印服务，也可以保存为 PDF 后自行打印。")
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("成绩单已生成")
            .setMessage(message)
            .setPositiveButton("打印") { _, _ -> printTranscript(document) }
            .setNeutralButton("保存 PDF") { _, _ -> saveTranscript(document) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun saveTranscript(document: TranscriptDocument) {
        pendingTranscript = document
        saveTranscriptLauncher.launch(document.fileName)
    }

    private fun printTranscript(document: TranscriptDocument) {
        val manager = requireContext().getSystemService(Context.PRINT_SERVICE) as? PrintManager
        if (manager == null) {
            toast("此设备不支持系统打印，请选择「保存 PDF」后使用其他应用打印。")
            return
        }
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes?,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback?,
                extras: Bundle?,
            ) {
                val info = PrintDocumentInfo.Builder(document.fileName)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                    .build()
                callback?.onLayoutFinished(info, oldAttributes != newAttributes)
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor?,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback?,
            ) {
                try {
                    val descriptor = destination?.fileDescriptor ?: error("打印服务未提供输出文件")
                    FileOutputStream(descriptor).use { output ->
                        output.write(document.bytes)
                        output.flush()
                    }
                    callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback?.onWriteFailed(e.message ?: "写入打印文件失败")
                }
            }
        }
        try {
            val attributes = PrintAttributes.Builder()
                .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                .build()
            manager.print("岭师助手-成绩单", adapter, attributes)
        } catch (e: Exception) {
            toast("无法启动系统打印，请选择「保存 PDF」后重试。")
        }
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
