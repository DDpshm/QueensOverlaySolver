package com.example.queenssolver

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private val reqCapture = 1001

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val d = resources.displayMetrics.density
        val pad = (20 * d).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
        }

        root.addView(TextView(this).apply {
            text = "퀸즈 풀이"
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
        })
        root.addView(TextView(this).apply {
            text = "1) '다른 앱 위에 표시'를 허용하세요.\n" +
                "2) '시작'을 누르고 화면 캡처 권한을 허용하세요 (가능하면 '화면 전체' 선택).\n" +
                "3) 퀸즈 퍼즐 화면으로 가서 떠 있는 Q 버튼을 누르면 퀸 위치가 표시됩니다.\n" +
                "   · Q 버튼을 누르면 다시 지워지고 새로 풀이합니다.\n" +
                "   · Q 버튼은 드래그해서 옮길 수 있어요.\n" +
                "   · 자동 인식이 안 되면 Q 버튼을 길게 눌러 보드 영역을 직접 지정하세요."
            textSize = 15f
            setPadding(0, pad, 0, pad)
        })

        root.addView(button("1) 다른 앱 위에 표시 허용") {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        })
        root.addView(button("2) 시작") { start() })
        root.addView(button("중지") {
            stopService(Intent(this, OverlayService::class.java))
            toast("중지했어요")
        })
        root.addView(button("수동 지정한 보드 영역 해제 (자동 인식으로 복귀)") {
            getSharedPreferences("q", MODE_PRIVATE).edit().clear().apply()
            toast("해제했어요")
        })

        setContentView(ScrollView(this).apply { addView(root) })

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    private fun button(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

    private fun start() {
        if (!Settings.canDrawOverlays(this)) {
            toast("먼저 1번에서 '다른 앱 위에 표시'를 허용해주세요")
            return
        }
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(mpm.createScreenCaptureIntent(), reqCapture)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != reqCapture) return
        if (resultCode == RESULT_OK && data != null) {
            val i = Intent(this, OverlayService::class.java)
                .putExtra("resultCode", resultCode)
                .putExtra("data", data)
            startForegroundService(i)
            toast("시작! 퀸즈 앱으로 이동해서 Q 버튼을 눌러보세요")
            moveTaskToBack(true)
        } else {
            toast("화면 캡처 권한이 거부되었어요")
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
