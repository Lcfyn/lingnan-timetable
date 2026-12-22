package com.lingnan.timetable.ui

import android.Manifest
import android.app.DatePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import com.lingnan.timetable.AppRepository
import com.lingnan.timetable.BuildConfig
import com.lingnan.timetable.R
import com.lingnan.timetable.TimetableApp
import com.lingnan.timetable.core.PeriodTimes
import com.lingnan.timetable.core.Terms
import com.lingnan.timetable.export.XlsxExporter
import com.lingnan.timetable.model.PeriodTime
import com.lingnan.timetable.model.Timetable
import com.lingnan.timetable.reminder.ReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class MeFragment : Fragment() {
    private lateinit var repo: AppRepository
    private lateinit var tvAvatar: TextView
    private lateinit var tvName: TextView
    private lateinit var tvStudent: TextView
    private lateinit var tvClass: TextView
    private lateinit var switchReminder: SwitchMaterial
    private lateinit var rowReminderAdvance: View
    private lateinit var tvReminderAdvance: TextView
    private lateinit var rowSemesterStart: View
    private lateinit var tvSemesterStart: TextView
    private lateinit var tvSemesterWeek: TextView
    private lateinit var rowPeriodTimes: View
    private lateinit var tvPeriodTimesSummary: TextView
    private lateinit var rowExportTimetable: View
    private lateinit var tvReminderStatus: TextView
    private lateinit var btnLogout: View
    private lateinit var tvVersion: TextView
    private lateinit var rowAboutApp: View
    private lateinit var rowFeedback: View

    private var suppressSwitch = false
    private var exportTimetable: Timetable? = null

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            enableReminder()
        } else {
            syncSwitch(false)
            toast("未授予通知权限，无法开启上课提醒。")
            refreshUi()
        }
    }

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument(XLSX_MIME),
    ) { uri: Uri? ->
        val toExport = exportTimetable
        exportTimetable = null
        if (uri == null || toExport == null) return@registerForActivityResult
        val appContext = context?.applicationContext ?: return@registerForActivityResult
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.openOutputStream(uri)?.use { stream ->
                        XlsxExporter.writeTimetable(stream, toExport)
                    } ?: error("无法打开导出文件")
                }.isSuccess
            }
            if (isAdded) {
                Toast.makeText(
                    appContext,
                    if (ok) "课表已导出到所选位置" else "导出失败，请检查存储位置后重试",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_me, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        repo = (requireActivity().application as TimetableApp).repository
        tvAvatar = view.findViewById(R.id.tv_me_avatar)
        tvName = view.findViewById(R.id.tv_me_name)
        tvStudent = view.findViewById(R.id.tv_me_student)
        tvClass = view.findViewById(R.id.tv_me_class)
        switchReminder = view.findViewById(R.id.switch_reminder)
        rowReminderAdvance = view.findViewById(R.id.row_reminder_advance)
        tvReminderAdvance = view.findViewById(R.id.tv_reminder_advance)
        rowSemesterStart = view.findViewById(R.id.row_semester_start)
        tvSemesterStart = view.findViewById(R.id.tv_semester_start)
        tvSemesterWeek = view.findViewById(R.id.tv_semester_week)
        rowPeriodTimes = view.findViewById(R.id.row_period_times)
        tvPeriodTimesSummary = view.findViewById(R.id.tv_period_times_summary)
        rowExportTimetable = view.findViewById(R.id.row_export_timetable)
        tvReminderStatus = view.findViewById(R.id.tv_reminder_status)
        btnLogout = view.findViewById(R.id.btn_logout)
        tvVersion = view.findViewById(R.id.tv_version)
        rowAboutApp = view.findViewById(R.id.row_about_app)
        rowFeedback = view.findViewById(R.id.row_feedback)

        switchReminder.setOnCheckedChangeListener { _, checked ->
            if (suppressSwitch) return@setOnCheckedChangeListener
            if (checked) requestEnableReminder()
            else {
                repo.setReminderEnabled(false)
                refreshUi()
            }
        }
        rowReminderAdvance.setOnClickListener { chooseAdvanceMinutes() }
        rowSemesterStart.setOnClickListener { chooseSemesterStartDate() }
        rowPeriodTimes.setOnClickListener { showPeriodEditor() }
        rowExportTimetable.setOnClickListener { exportCurrentTimetable() }
        rowAboutApp.setOnClickListener {
            startActivity(Intent(requireContext(), AboutActivity::class.java))
        }
        rowFeedback.setOnClickListener { showFeedbackDialog() }
        btnLogout.setOnClickListener { confirmLogout() }
        refreshUi()
        UiMotion.stagger(view, initialDelay = 30L, step = 55L)
    }

    override fun onResume() {
        super.onResume()
        if (::repo.isInitialized && view != null) refreshUi()
    }

    private fun syncSwitch(checked: Boolean) {
        suppressSwitch = true
        switchReminder.isChecked = checked
        suppressSwitch = false
    }

    private fun refreshUi() {
        val selected = repo.getTerm("timetable")
        var timetable = repo.cachedTimetable(selected.year, selected.term)
        if (timetable?.student?.name.isNullOrBlank()) {
            val current = Terms.current()
            timetable = repo.cachedTimetable(current.year, current.term) ?: timetable
        }
        val student = timetable?.student
        val name = student?.name?.takeIf { it.isNotBlank() } ?: repo.studentName()
        tvAvatar.text = if (name.isNotBlank()) name.take(1) else "岭"
        tvName.text = if (name.isNotBlank()) "$name，你好" else "同学，你好"
        val studentId = student?.studentId?.takeIf { it.isNotBlank() } ?: repo.username()
        tvStudent.text = "学号：${studentId.ifBlank { "—" }}"
        val classParts = listOfNotNull(
            student?.className?.takeIf { it.isNotBlank() },
            student?.major?.takeIf { it.isNotBlank() },
            student?.college?.takeIf { it.isNotBlank() },
        )
        tvClass.text = if (classParts.isNotEmpty()) {
            classParts.joinToString(" · ")
        } else {
            "登录并刷新课表后显示班级信息"
        }
        tvVersion.text = "${getString(R.string.app_name)} Android ${versionName()}"

        val enabled = repo.reminderEnabled()
        syncSwitch(enabled)
        val advance = repo.reminderAdvanceMinutes()
        tvReminderAdvance.text = "$advance 分钟"
        rowReminderAdvance.isEnabled = enabled
        rowReminderAdvance.alpha = if (enabled) 1f else 0.45f
        tvReminderStatus.text = if (!enabled) {
            "关闭提醒后不会发送通知。开启后将在每节课前提醒你。"
        } else if (!ReminderScheduler.canScheduleExact(requireContext())) {
            "已开启：每节课前 $advance 分钟提醒。系统暂未允许精确闹钟，提醒可能稍有延迟，可点击上方开关重新授权或到系统设置中开启“闹钟和提醒”。"
        } else {
            "已开启：每节课前 $advance 分钟提醒。提醒由本机生成，请保持通知权限开启。"
        }
        val startDate = repo.semesterStartDate()
        if (startDate == null) {
            tvSemesterStart.text = "未设置"
            tvSemesterWeek.text = "设置开学日期后，将自动推算当前教学周（开学所在周为第 1 周）。"
        } else {
            tvSemesterStart.text = START_DATE_FORMAT.format(startDate)
            val week = repo.currentWeek()
            tvSemesterWeek.text = when {
                week < 1 -> "尚未开学，当前还没有进入教学周。"
                week > 30 -> "已按开学日期推算为第 $week 教学周，请确认开学日期是否正确。"
                else -> "当前为第 $week 教学周（根据开学日期自动推算）。"
            }
        }
        val periods = repo.periodTimes()
        tvPeriodTimesSummary.text = "${periods.size} 节 · ${periods.firstOrNull()?.start ?: "--:--"}–${periods.lastOrNull()?.end ?: "--:--"}"
    }

    private fun requestEnableReminder() {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            enableReminder()
        }
    }

    private fun enableReminder() {
        repo.setReminderEnabled(true)
        refreshUi()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !ReminderScheduler.canScheduleExact(requireContext())) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("允许精确提醒")
                .setMessage("系统当前未允许本应用设置精确闹钟，上课提醒可能稍有延迟。请在系统设置中允许“闹钟和提醒”。")
                .setNegativeButton("暂不", null)
                .setPositiveButton("去设置") { _, _ ->
                    try {
                        startActivity(
                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                                .setData(Uri.parse("package:${requireContext().packageName}")),
                        )
                    } catch (_: Exception) {
                        toast("无法打开系统设置，请手动到系统设置中允许“闹钟和提醒”。")
                    }
                }
                .show()
        }
    }

    private fun chooseAdvanceMinutes() {
        if (!repo.reminderEnabled()) {
            toast("请先开启上课提醒。")
            return
        }
        val options = intArrayOf(5, 10, 15, 30, 60)
        val labels = options.map { "提前 $it 分钟" }.toTypedArray()
        val currentIndex = options.indexOf(repo.reminderAdvanceMinutes()).let { if (it >= 0) it else 2 }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("提前提醒时间")
            .setSingleChoiceItems(labels, currentIndex) { dialog, which ->
                repo.setReminderAdvanceMinutes(options[which])
                dialog.dismiss()
                refreshUi()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun chooseSemesterStartDate() {
        val initial = repo.semesterStartDate() ?: LocalDate.now()
        val picker = DatePickerDialog(
            requireContext(),
            { _, year, month, dayOfMonth ->
                repo.setSemesterStartDate(LocalDate.of(year, month + 1, dayOfMonth))
                refreshUi()
                val week = repo.currentWeek()
                toast(if (week >= 1) "开学日期已保存，当前为第 $week 教学周。" else "开学日期已保存。")
            },
            initial.year,
            initial.monthValue - 1,
            initial.dayOfMonth,
        )
        picker.show()
    }

    private fun showFeedbackDialog() {
        val email = getString(R.string.feedback_email)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("软件反馈")
            .setMessage("联系邮箱：$email")
            .setNeutralButton("复制邮箱") { _, _ -> copyFeedbackEmail(email) }
            .setNegativeButton("关闭", null)
            .setPositiveButton("发送邮件") { _, _ -> sendFeedbackEmail(email) }
            .show()
    }

    private fun sendFeedbackEmail(email: String) {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")).apply {
            putExtra(Intent.EXTRA_SUBJECT, "${getString(R.string.app_name)}反馈（Android ${versionName()}）")
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            copyFeedbackEmail(email)
            toast("未找到可用的邮件应用，邮箱已复制：$email")
        }
    }

    private fun copyFeedbackEmail(email: String) {
        val clipboard = requireContext().getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("联系邮箱", email))
        toast("邮箱已复制：$email")
    }

    private fun showPeriodEditor() {
        val content = layoutInflater.inflate(R.layout.dialog_period_times, null)
        val container = content.findViewById<LinearLayout>(R.id.period_editor_container)
        val current = repo.periodTimes()
        val inputs = mutableListOf<Pair<EditText, EditText>>()
        val rowPad = requireContext().dp(4f).toInt()
        val labelWidth = requireContext().dp(58f).toInt()
        for (index in 0 until 12) {
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, rowPad, 0, rowPad)
            }
            val label = TextView(requireContext()).apply {
                text = "第${index + 1}节"
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                textSize = 13f
            }
            val start = makeTimeInput(current.getOrNull(index)?.start.orEmpty(), "开始")
            val dash = TextView(requireContext()).apply {
                text = "–"
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            }
            val end = makeTimeInput(current.getOrNull(index)?.end.orEmpty(), "结束")
            row.addView(label, LinearLayout.LayoutParams(labelWidth, ViewGroup.LayoutParams.WRAP_CONTENT))
            row.addView(start, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(dash, LinearLayout.LayoutParams(requireContext().dp(22f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT))
            row.addView(end, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            container.addView(row)
            inputs.add(start to end)
        }
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle("上课时间（24 小时制）")
            .setView(content)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val periods = inputs.map { (start, end) ->
                    PeriodTime(start.text.toString().trim(), end.text.toString().trim())
                }
                val invalid = periods.indexOfFirst { !PeriodTimes.validRange(it) }
                if (invalid >= 0) {
                    inputs[invalid].first.error = "请输入 HH:mm 格式的开始时间"
                    inputs[invalid].second.error = "结束时间需晚于开始时间"
                    return@setOnClickListener
                }
                repo.savePeriodTimes(periods)
                refreshUi()
                dialog.dismiss()
                toast("上课时间已保存，课表与提醒已按新时间显示。")
            }
        }
        dialog.show()
    }

    private fun makeTimeInput(value: String, hintText: String): EditText =
        EditText(requireContext()).apply {
            hint = "$hintText HH:mm"
            setText(value)
            inputType = InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_TIME
            setSingleLine(true)
            textSize = 14f
            setSelectAllOnFocus(true)
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(context, R.color.text_hint))
            setBackgroundResource(R.drawable.bg_input_compact)
            val horizontal = context.dp(12f).toInt()
            val vertical = context.dp(8f).toInt()
            setPadding(horizontal, vertical, horizontal, vertical)
        }

    private fun exportCurrentTimetable() {
        val term = repo.getTerm("timetable")
        val timetable = repo.cachedTimetable(term.year, term.term)
        if (timetable == null || timetable.courses.isEmpty()) {
            toast("还没有可导出的课表，请先在“课表”页刷新。")
            return
        }
        exportTimetable = timetable
        exportLauncher.launch("课表_${term.year}_${term.term}.xlsx")
    }

    private fun confirmLogout() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("退出登录")
            .setMessage("退出后会清除本机保存的课表、成绩、考试缓存和登录 Cookie，但会保留提醒与作息偏好。确认退出吗？")
            .setNegativeButton("取消", null)
            .setPositiveButton("退出") { _, _ ->
                repo.logout()
                val activity = requireActivity()
                activity.startActivity(
                    Intent(activity, LoginActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                activity.finish()
            }
            .show()
    }

    private fun versionName(): String = BuildConfig.VERSION_NAME

    companion object {
        private val START_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy年M月d日")
    }
}
