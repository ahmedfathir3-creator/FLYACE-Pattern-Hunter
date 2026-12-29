package com.forsa.flyace

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.widget.*

class MainActivity : Activity() {
    private val rounds = mutableListOf<Double>()
    private lateinit var history: TextView
    private lateinit var stats: TextView
    private lateinit var entry: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("rounds", MODE_PRIVATE)
        rounds.addAll(prefs.getString("values", "")!!.split(",").mapNotNull { it.toDoubleOrNull() }.takeLast(500))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 32, 24, 24)
            setBackgroundColor(Color.rgb(17, 19, 24))
        }
        fun label(value: String, size: Float, color: Int = Color.WHITE) =
            TextView(this).apply { text = value; textSize = size; setTextColor(color); setPadding(0, 8, 0, 12) }
        root.addView(label("FLYACE Pattern Hunter", 25f))
        root.addView(label("سجّل نتائج الجولات لتحليل السجل إحصائيًا", 15f, Color.LTGRAY))
        entry = EditText(this).apply {
            hint = "مثال: 1.45"
            inputType = 8194
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        root.addView(entry)
        val add = Button(this).apply { text = "إضافة نتيجة الجولة" }
        root.addView(add)
        stats = label("", 16f)
        root.addView(stats)
        history = label("", 14f, Color.LTGRAY)
        root.addView(ScrollView(this).apply { addView(history) }, LinearLayout.LayoutParams(-1, 0, 1f))
        add.setOnClickListener {
            val value = entry.text.toString().trim().replace(',', '.').toDoubleOrNull()
            if (value == null || value < 1.0 || value > 100000.0) {
                Toast.makeText(this, "أدخل رقمًا صحيحًا يبدأ من 1.00", Toast.LENGTH_SHORT).show()
            } else {
                rounds.add(value)
                while (rounds.size > 500) rounds.removeAt(0)
                prefs.edit().putString("values", rounds.joinToString(",")).apply()
                entry.text.clear()
                render()
            }
        }
        val clear = Button(this).apply { text = "مسح السجل" }
        root.addView(clear)
        clear.setOnClickListener {
            rounds.clear()
            prefs.edit().remove("values").apply()
            render()
        }
        setContentView(root)
        render()
    }

    private fun render() {
        if (rounds.isEmpty()) {
            stats.text = "عدد الجولات: 0\nأضف النتائج يدويًا لبدء التحليل."
            history.text = ""
            return
        }
        val under2 = rounds.count { it < 2.0 }
        val from2to5 = rounds.count { it >= 2.0 && it < 5.0 }
        val over5 = rounds.count { it >= 5.0 }
        val avg = rounds.average()
        stats.text = "عدد الجولات: ${rounds.size}\nالمتوسط: ${"%.2f".format(avg)}x\nأقل من 2x: $under2 (${pct(under2)}%)\nمن 2x إلى أقل من 5x: $from2to5 (${pct(from2to5)}%)\n5x فأكثر: $over5 (${pct(over5)}%)\n\nهذه إحصاءات للماضي وليست توقعًا مضمونًا للجولة التالية."
        history.text = "أحدث النتائج (الأحدث أولًا):\n" + rounds.takeLast(30).asReversed().joinToString("   •   ") { "%.2fx".format(it) }
    }

    private fun pct(count: Int) = "%.1f".format(count * 100.0 / rounds.size)
}
