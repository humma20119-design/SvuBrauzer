package uz.avtobrauzer

import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class ScenarioActivity : AppCompatActivity() {
    private lateinit var nameE: EditText
    private lateinit var jsonE: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_scenario)
        applySystemInsets(findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0))
        nameE = findViewById(R.id.name)
        jsonE = findViewById(R.id.json)

        val orig = intent.getStringExtra("name")
        if (orig != null) {
            nameE.setText(orig)
            jsonE.setText(try { Scenarios.loadText(this, orig) } catch (e: Exception) { "" })
        } else {
            jsonE.setText(Help.TEMPLATE)
        }

        findViewById<Button>(R.id.save).setOnClickListener { save()?.let { toast("Saqlandi: $it") } }
        findViewById<Button>(R.id.run).setOnClickListener {
            save()?.let { n ->
                Runner.start(this, Scenarios.load(this, n), n)
                finish()
            }
        }
        findViewById<Button>(R.id.schedule).setOnClickListener { save()?.let { askSchedule(it) } }
        findViewById<Button>(R.id.delete).setOnClickListener {
            val n = Scenarios.safeName(nameE.text.toString())
            AlertDialog.Builder(this)
                .setMessage("'$n' o'chirilsinmi?")
                .setPositiveButton("Ha") { _, _ -> Scenarios.delete(this, n); finish() }
                .setNegativeButton("Yo'q", null)
                .show()
        }
        findViewById<Button>(R.id.help).setOnClickListener {
            val tv = TextView(this).apply {
                text = Help.TEXT
                setTextIsSelectable(true)
                textSize = 12f
                typeface = android.graphics.Typeface.MONOSPACE
                setPadding(32, 24, 32, 24)
            }
            AlertDialog.Builder(this)
                .setTitle("Buyruqlar")
                .setView(android.widget.ScrollView(this).apply { addView(tv) })
                .setPositiveButton("OK", null)
                .show()
        }
    }

    private fun save(): String? {
        val n = Scenarios.safeName(nameE.text.toString())
        if (n.isBlank()) {
            toast("Nom kiriting (lotin harflari, raqam, - _)")
            return null
        }
        return try {
            Scenarios.save(this, n, jsonE.text.toString())
            nameE.setText(n)
            n
        } catch (e: Exception) {
            toast("Xato: ${e.message}")
            null
        }
    }

    private fun askSchedule(name: String) {
        val e = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText("60")
            hint = "Daqiqa (kamida 15)"
        }
        AlertDialog.Builder(this)
            .setTitle("'$name' — har necha daqiqada?")
            .setView(e)
            .setPositiveButton("Jadvalga qo'yish") { _, _ ->
                val m = e.text.toString().toLongOrNull() ?: 60
                Scenarios.schedule(this, name, m)
                toast("Har ${m.coerceAtLeast(15)} daqiqada ishlaydi")
            }
            .setNeutralButton("Jadvaldan olish") { _, _ ->
                Scenarios.unschedule(this, name)
                toast("Jadvaldan olindi")
            }
            .setNegativeButton("Bekor", null)
            .show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
