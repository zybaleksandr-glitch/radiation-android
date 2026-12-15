package ua.gov.meteo.vinnytsia.radiation

import android.Manifest
import android.app.AlarmManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.time.Instant
import java.time.format.DateTimeFormatter

class MainActivity : AppCompatActivity() {

    private lateinit var config: AppConfig

    private lateinit var tvKyivTime: TextView
    private lateinit var tvSlotTime: TextView
    private lateinit var tvMeasureTime: TextView
    private lateinit var tvTransferWindow: TextView
    private lateinit var spinnerOperator: Spinner
    private lateinit var etRadiation: EditText
    private lateinit var chkSound: CheckBox
    private lateinit var tvStatus: TextView
    private lateinit var btnCreate: Button
    private lateinit var btnEmail: Button
    private lateinit var btnTestAlarm: Button
    private lateinit var btnImportTemplate: Button
    private lateinit var tvAlarmInfo: TextView

    private var currentSlotInfo: ControlSlot? = null
    private var lastCreatedReport: GeneratedReport? = null

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            refreshState()
            handler.postDelayed(this, 1000)
        }
    }

    private val requestNotifPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(
                this,
                "Без дозволу на сповіщення фонові сигнали не відображатимуться.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val pickTemplateLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                contentResolver.openInputStream(uri)?.use { stream ->
                    DocxGenerator.saveCustomTemplate(this, stream)
                }
                Toast.makeText(this, "Новий шаблон template.docx збережено!", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                showError("Помилка завантаження шаблону", e.message ?: "Невідома помилка")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        config = AppConfig(this)
        ReminderReceiver.ensureNotificationChannel(this)

        tvKyivTime = findViewById(R.id.tvKyivTime)
        tvSlotTime = findViewById(R.id.tvSlotTime)
        tvMeasureTime = findViewById(R.id.tvMeasureTime)
        tvTransferWindow = findViewById(R.id.tvTransferWindow)
        spinnerOperator = findViewById(R.id.spinnerOperator)
        etRadiation = findViewById(R.id.etRadiation)
        chkSound = findViewById(R.id.chkSound)
        tvStatus = findViewById(R.id.tvStatus)
        btnCreate = findViewById(R.id.btnCreate)
        btnEmail = findViewById(R.id.btnEmail)
        btnTestAlarm = findViewById(R.id.btnTestAlarm)
        btnImportTemplate = findViewById(R.id.btnImportTemplate)
        tvAlarmInfo = findViewById(R.id.tvAlarmInfo)

        setupOperatorSpinner()
        setupListeners()
        requestPermissionsIfNeeded()

        tvAlarmInfo.text = AlarmScheduler.scheduleNextReminder(this)
        refreshState()
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
        tvAlarmInfo.text = AlarmScheduler.scheduleNextReminder(this)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    private fun requestPermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requestNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (!am.canScheduleExactAlarms()) {
                AlertDialog.Builder(this)
                    .setTitle("Дозвіл на точні будильники")
                    .setMessage("Щоб звукові сигнали спрацьовували рівно за 5 хв навіть при вимкненому екрані, дозвольте додатку планувати точні будильники.")
                    .setPositiveButton("Відкрити налаштування") { _, _ ->
                        startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
                    }
                    .setNegativeButton("Пізніше", null)
                    .show()
            }
        }
    }

    private fun setupOperatorSpinner() {
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, AppConfig.OPERATORS)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinnerOperator.adapter = adapter

        val savedIdx = AppConfig.OPERATORS.indexOf(config.lastOperator)
        spinnerOperator.setSelection(if (savedIdx >= 0) savedIdx else 0)

        spinnerOperator.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                config.lastOperator = AppConfig.OPERATORS[position]
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun setupListeners() {
        chkSound.isChecked = config.soundEnabled
        chkSound.setOnCheckedChangeListener { _, isChecked ->
            config.soundEnabled = isChecked
            tvAlarmInfo.text = AlarmScheduler.scheduleNextReminder(this)
        }

        etRadiation.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                validateRadiationInput()
            }
        })

        btnCreate.setOnClickListener { onCreateReportClick() }
        btnEmail.setOnClickListener { onSendEmailClick() }

        btnTestAlarm.setOnClickListener {
            ReminderReceiver.triggerAlarmNotification(
                this,
                "Тестовий сигнал радіаційного контролю",
                "Перевірка звукового нагадування пройшла успішно!"
            )
        }

        btnImportTemplate.setOnClickListener {
            pickTemplateLauncher.launch(
                arrayOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document")
            )
        }
    }

    private fun refreshState() {
        val utcNow = Instant.now()
        val kyivNow = ScheduleHelper.kyivNow(utcNow)

        tvKyivTime.text = kyivNow.format(DateTimeFormatter.ofPattern("HH:mm:ss   dd.MM.yyyy"))

        val slot = ScheduleHelper.getCurrentControlSlot(utcNow)
        currentSlotInfo = slot

        if (slot != null) {
            tvSlotTime.setTextColor(ContextCompat.getColor(this, R.color.primary))
            tvSlotTime.text = "${slot.slotLocal.format(DateTimeFormatter.ofPattern("HH:mm"))}   ${slot.slotLocal.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))}"
            tvMeasureTime.text = "${slot.measureTime.format(DateTimeFormatter.ofPattern("HH:mm"))}   ${slot.measureTime.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))}"
            tvTransferWindow.text = ScheduleHelper.formatTransferWindow(slot.windowStart, slot.windowEnd)

            etRadiation.isEnabled = true
            spinnerOperator.isEnabled = true

            val report = lastCreatedReport
            btnEmail.isEnabled = (report != null && report.utcSlotKey == slot.utcSlotKey && report.workFile.exists())
        } else {
            val nextSlot = ScheduleHelper.getNextControlSlot(utcNow)
            tvSlotTime.setTextColor(Color.BLACK)
            tvSlotTime.text = "—"
            tvMeasureTime.text = "—"
            tvTransferWindow.text = ScheduleHelper.formatTransferWindow(nextSlot.windowStart, nextSlot.windowEnd)

            etRadiation.isEnabled = false
            spinnerOperator.isEnabled = false
            btnEmail.isEnabled = false
        }

        validateRadiationInput()
    }

    private fun validateRadiationInput() {
        if (currentSlotInfo == null) {
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_error))
            tvStatus.text = "Зараз немає дозволеного часу для передачі."
            btnCreate.isEnabled = false
            return
        }

        val text = etRadiation.text.toString().trim()
        if (text.isEmpty()) {
            tvStatus.setTextColor(Color.BLACK)
            tvStatus.text = "Введіть значення радіаційного фону."
            btnCreate.isEnabled = false
            return
        }

        val value = text.toIntOrNull()
        if (value == null) {
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_error))
            tvStatus.text = "Допускається введення лише цілих чисел."
            btnCreate.isEnabled = false
            return
        }

        if (value < 6) {
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_error))
            tvStatus.text = "Низький рівень радіації. Перевірте введені дані."
            btnCreate.isEnabled = false
            return
        }

        if (value > 24) {
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_error))
            tvStatus.text = "Високий рівень радіації. Перевірте введені дані."
            btnCreate.isEnabled = false
            return
        }

        tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_ok))
        tvStatus.text = "Дані введено правильно."
        btnCreate.isEnabled = true
    }

    private fun onCreateReportClick() {
        val slot = currentSlotInfo ?: return
        validateRadiationInput()
        if (!btnCreate.isEnabled) return

        val radiation = etRadiation.text.toString().trim().toInt()
        val operator = spinnerOperator.selectedItem.toString()

        try {
            val report = DocxGenerator.generate(this, slot, radiation, operator)
            lastCreatedReport = report
            btnEmail.isEnabled = true
            etRadiation.text.clear()

            AlertDialog.Builder(this)
                .setTitle("Файл сформовано")
                .setMessage("Назва:\n${report.fileName}\n\nРозмір: ${report.sizeBytes / 1024} КБ\n\nНатисніть «ВІДПРАВИТИ В THUNDERBIRD».")
                .setPositiveButton("OK", null)
                .show()
        } catch (e: Exception) {
            showError("Помилка формування файла", e.message ?: "Невідома помилка")
        }
    }

    private fun onSendEmailClick() {
        val slot = ScheduleHelper.getCurrentControlSlot(Instant.now())
        if (slot == null) {
            showError("Передача файлу", "Зараз немає дозволеного часу для передачі.")
            return
        }

        val report = lastCreatedReport
        if (report == null || !report.workFile.exists()) {
            showError("Передача файлу", "Сформований файл не знайдено. Сформуйте його повторно.")
            return
        }

        if (report.utcSlotKey != slot.utcSlotKey) {
            showError("Передача файлу", "Сформований файл не відповідає поточному строку передачі.")
            return
        }

        val currentHash = DocxGenerator.computeSha256(report.workFile)
        if (currentHash != report.sha256) {
            showError("Передача файлу", "Файл був змінений після формування програмою.")
            return
        }

        try {
            val fileUri = FileProvider.getUriForFile(
                this,
                "${packageName}.fileprovider",
                report.workFile
            )

            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                putExtra(Intent.EXTRA_EMAIL, arrayOf(AppConfig.MAIL_TO))
                putExtra(Intent.EXTRA_SUBJECT, AppConfig.MAIL_SUBJECT)
                putExtra(Intent.EXTRA_STREAM, fileUri)
                clipData = ClipData.newRawUri("DOCX Report", fileUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            // Шукаємо встановлений Thunderbird для Android
            val thunderbirdPkg = findInstalledPackage(
                listOf("net.thunderbird.android", "net.thunderbird.android.beta", "com.fsck.k9")
            )

            if (thunderbirdPkg != null) {
                sendIntent.setPackage(thunderbirdPkg)
                startActivity(sendIntent)
            } else {
                startActivity(Intent.createChooser(sendIntent, "Відправити звіт через пошту"))
            }
        } catch (e: Exception) {
            showError("Помилка запуску пошти", e.message ?: "Не вдалося відкрити Thunderbird")
        }
    }

    private fun findInstalledPackage(candidates: List<String>): String? {
        for (pkg in candidates) {
            try {
                packageManager.getPackageInfo(pkg, 0)
                return pkg
            } catch (_: PackageManager.NameNotFoundException) {
            }
        }
        return null
    }

    private fun showError(title: String, message: String) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("OK", null)
            .show()
    }
}
