package com.arin

import android.os.SystemClock
import android.view.MotionEvent
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arin.webai.PageJs
import com.arin.webai.WebAiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Web AI 📎 button inside Android's real WebView: a file reaches (1) a site's own upload field, (2) a chat box that
 * takes pasted files, and (3) a text-only site gets the text instead — and nothing is ever sent by itself.
 */
@RunWith(AndroidJUnit4::class)
class WebAiPageTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    private suspend fun page(html: String): WebView {
        val w = withContext(Dispatchers.Main) {
            val v = WebView(ctx).apply {
                settings.javaScriptEnabled = true; settings.domStorageEnabled = true
                isFocusable = true; isFocusableInTouchMode = true
            }
            rule.activity.setContentView(v)
            v.loadDataWithBaseURL("https://chat.example.test/", html, "text/html", "utf-8", null)
            v.requestFocus()
            v
        }
        repeat(100) { if (PageJs.eval(w, "document.readyState") == "complete") return w; delay(100) }
        return w
    }

    /** A real finger tap on an element, like the owner tapping the site's chat box before attaching a file. */
    private suspend fun tap(w: WebView, id: String) = withContext(Dispatchers.Main) {
        delay(300)
        val r = PageJs.eval(w, "(function(){var e=document.getElementById('" + id + "');if(!e)return '';var r=e.getBoundingClientRect();" +
            "return ((r.left+r.width/2)*devicePixelRatio)+','+((r.top+r.height/2)*devicePixelRatio);})()")
        val xy = r.split(',').mapNotNull { it.toFloatOrNull() }
        if (xy.size == 2) {
            val t = SystemClock.uptimeMillis()
            w.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, xy[0], xy[1], 0))
            w.dispatchTouchEvent(MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_UP, xy[0], xy[1], 0))
        }
        delay(300)
        // JS focus() alone does not activate a contenteditable in Android WebView; a real tap does.
        if (PageJs.eval(w, "document.activeElement && document.activeElement.id") != id) {
            PageJs.eval(w, "var e=document.getElementById('" + id + "'); if(e) e.focus(); 'ok'")
        }
    }

    private val bytes = ByteArray(5_000) { (it % 251).toByte() }

    @Test fun fileGoesToTheSitesOwnUploadField() = runBlocking(Dispatchers.Main) {
        val w = page("""<html><body><textarea></textarea>
            <input type="file" style="display:none" onchange="window.got=this.files[0].name+':'+this.files[0].size+':'+this.files[0].type">
            </body></html>""")
        assertEquals("input", PageJs.giveFile(w, bytes, "report.pdf", "application/pdf"))
        assertEquals("report.pdf:5000:application/pdf", PageJs.eval(w, "String(window.got)"))
        w.destroy()
    }

    @Test fun filePastedIntoAChatBoxThatTakesFiles() = runBlocking(Dispatchers.Main) {
        val w = page("""<html><body><div id="box" contenteditable="true" style="width:300px;height:80px"></div>
            <script>document.getElementById('box').addEventListener('paste', function(e){
              var f = e.clipboardData && e.clipboardData.files[0]; if (f) { e.preventDefault(); window.got = f.name + ':' + f.size; } });</script>
            </body></html>""")
        tap(w, "box")   // the owner taps the chat box first
        assertEquals("pasted", PageJs.giveFile(w, bytes, "photo.png", "image/png"))
        assertEquals("photo.png:5000", PageJs.eval(w, "String(window.got)"))
        w.destroy()
    }

    @Test fun textOnlySiteGetsTheTextAndNothingIsSent() = runBlocking(Dispatchers.Main) {
        val w = page("""<html><body><form onsubmit="window.sent=1;return false"><textarea id="t" style="width:300px;height:80px"></textarea>
            <button>Send</button></form></body></html>""")
        assertEquals("needsfocus", PageJs.giveFile(w, bytes, "app.zip", "application/zip"))   // never a guess at the box
        tap(w, "t")
        assertEquals("ignored", PageJs.giveFile(w, bytes, "app.zip", "application/zip"))
        val part = WebAiText.parts("notes.txt", "line one\nline \"two\" </script>")[0]
        assertEquals("ok", PageJs.insertText(w, part))
        val v = PageJs.eval(w, "document.getElementById('t').value")
        assertTrue(v, v.contains("[File: notes.txt]") && v.contains("line one") && v.contains("/script>"))
        assertEquals("nothing was sent by itself", "undefined", PageJs.eval(w, "String(window.sent)"))
        w.destroy()
    }

    @Test fun backgroundAskTypesAndSendsWithTheSitesButton() = runBlocking(Dispatchers.Main) {
        val w = page("""<html><body><form onsubmit="window.sent=document.getElementById('t').value;return false">
            <textarea id="t" style="width:300px;height:80px"></textarea><button aria-label="Send message">→</button></form></body></html>""")
        tap(w, "t")
        assertEquals("ok", PageJs.insertText(w, "What is 2+2?"))
        assertEquals("ok", PageJs.send(w, "button"))
        assertEquals("What is 2+2?", PageJs.eval(w, "String(window.sent)"))
        w.destroy()
    }
}
