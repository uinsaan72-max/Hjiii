package com.arrowy.solver

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val reqCapture = 77

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val l = LinearLayout(this)
        l.orientation = LinearLayout.VERTICAL
        l.setPadding(48, 96, 48, 48)
        val t = TextView(this)
        t.textSize = 17f
        t.text = "Arrowy Solver\n\n" +
            "1. Pehle 'Screen capture shuru karo' dabao aur 'Start now' dabao.\n" +
            "2. Phir 'Accessibility settings kholo' dabao aur 'Arrowy Solver' ko ON karo.\n" +
            "3. Arrowy game kholo aur koi level shuru karo.\n" +
            "4. Screen ke neeche START button dikhega. Usse dabao.\n\n" +
            "App arrows ko apne aap tap karega. Ad aate hi, ya board na dikhne par, ya kuch atakne par ye khud ruk jayega. STOP dabakar kabhi bhi rok sakte ho."
        val b1 = Button(this)
        b1.text = "1. Screen capture shuru karo"
        b1.setOnClickListener {
            val m = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            startActivityForResult(m.createScreenCaptureIntent(), reqCapture)
        }
        val b2 = Button(this)
        b2.text = "2. Accessibility settings kholo"
        b2.setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        l.addView(t)
        l.addView(b1)
        l.addView(b2)
        setContentView(l)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == reqCapture) {
            if (resultCode == RESULT_OK && data != null) {
                val i = Intent(this, CaptureService::class.java)
                i.putExtra("code", resultCode)
                i.putExtra("data", data)
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
                Toast.makeText(this, "Screen capture ON ho gaya", Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(this, "Permission nahi mili", Toast.LENGTH_LONG).show()
            }
        }
    }
}
