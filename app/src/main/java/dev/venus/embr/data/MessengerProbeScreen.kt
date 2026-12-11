package dev.venus.embr.data

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Records what Tumblr's own web messenger asks its server for.
 *
 * This exists to answer one question: can a third-party client read messages at
 * all? The official Android app's chat endpoints are gated to Tumblr's own
 * consumer key (a valid user token gets 404 code 5003 on
 * /v2/chats/bulkshare/post), so the only remaining door is the web session that
 * the messenger WebView already holds. Watching that page's own requests says
 * which endpoints it uses and which headers they need.
 *
 * Open it with:
 *   adb shell am start -n dev.venus.embr/.MainActivity --es route probe
 * then read the log:
 *   adb logcat -d | grep MessengerProbe
 */
object MessengerProbe {
    private const val TAG = "MessengerProbe"

    fun log(line: String) {
        Log.i(TAG, line)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MessengerProbeScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val web = remember {
        WebView(context).apply {
            addJavascriptInterface(
                object {
                    @android.webkit.JavascriptInterface
                    fun log(line: String) = MessengerProbe.log(line)
                },
                "embrBridge",
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = settings.userAgentString
                ?.replace("; wv", "")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    MessengerProbe.log("page loaded: $url")
                    view.evaluateJavascript(WATCH_JS, null)
                }
            }
            loadUrl("https://www.tumblr.com/messaging")
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { web.destroy() }
        }
    }
    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { web }, modifier = Modifier.fillMaxSize())
        Text("Probe running. Requests are in logcat under MessengerProbe.")
    }
}

/** Hooks fetch and XHR before the page's own code runs, then reports each call. */
private const val WATCH_JS = """
(function () {
  try {
    var ls = [];
    for (var i = 0; i < localStorage.length; i++) {
      var k = localStorage.key(i);
      var v = localStorage.getItem(k) || '';
      ls.push(k + '=' + v.slice(0, 60) + ' (len ' + v.length + ')');
    }
    window.embrBridge.log('STORAGE ' + ls.join(' | '));
    var ss = [];
    for (var j = 0; j < sessionStorage.length; j++) {
      var k2 = sessionStorage.key(j);
      ss.push(k2 + ' (len ' + (sessionStorage.getItem(k2) || '').length + ')');
    }
    window.embrBridge.log('SESSION ' + ss.join(' | '));
    var metas = [];
    document.querySelectorAll('meta').forEach(function (m) {
      if (m.name || m.getAttribute('property')) {
        metas.push((m.name || m.getAttribute('property')) + '=' + String(m.content || '').slice(0, 40));
      }
    });
    window.embrBridge.log('META ' + metas.join(' | ').slice(0, 600));
    window.embrBridge.log('COOKIE ' + document.cookie.split('; ').map(function (c) { return c.split('=')[0]; }).join(','));
  } catch (e) { window.embrBridge.log('ERRSETUP ' + e); }
  if (window.__embrProbe) return;
  (async function () {
    try {
      var raw = sessionStorage.getItem('krakenSession') || '';
      var tok = raw;
      try {
        var sess = JSON.parse(raw);
        window.embrBridge.log('SESSIONKEYS ' + Object.keys(sess).join(','));
        tok = sess.token || sess.accessToken || sess.krakenToken || raw;
      } catch (e) {
        window.embrBridge.log('SESSIONRAW head=' + raw.slice(0, 3) + ' len=' + raw.length);
      }
      window.embrBridge.log('TOKENLEN ' + String(tok).length);
      var h = {
        'Authorization': 'Bearer ' + tok,
        'Accept': 'application/json;format=camelcase',
        'X-Version': 'redpop/3/0//redpop/'
      };
      var r = await fetch('/api/v2/conversations?participant=venus--fire.tumblr.com', { headers: h, credentials: 'include' });
      var j = await r.json();
      var list = (j.response && (j.response.conversations || j.response)) || [];
      window.embrBridge.log('CONVLIST ' + r.status + ' n=' + (Array.isArray(list) ? list.length : 'object') + ' first=' + JSON.stringify(Array.isArray(list) ? list[0] : list).slice(0, 400));
      var csrfCandidates = [];
      try {
        csrfCandidates.push('meta=' + ((document.querySelector('meta[name="csrf-token"]') || {}).content || ''));
        for (var key in window) {
          if (/csrf/i.test(key)) csrfCandidates.push(key + '=' + String(window[key]).slice(0, 40));
        }
        csrfCandidates.push('cookieFormKey=' + ((document.cookie.match(/tumblr_form_key=([^;]+)/) || [])[1] || ''));
      } catch (e) {}
      window.embrBridge.log('CSRF ' + csrfCandidates.join(' | '));
      if (Array.isArray(list) && list.length) {
        var id = list[0].id || list[0].conversationId;
        window.embrBridge.log('FIRSTID ' + id + ' keys=' + Object.keys(list[0]).slice(0, 12).join(','));
        try {
          var post1 = await fetch('/api/v2/conversations/messages', {
            method: 'POST',
            credentials: 'include',
            headers: Object.assign({}, h, { 'Content-Type': 'application/x-www-form-urlencoded' }),
            body: 'participant=magentadogthing.tumblr.com&conversation_id=' + id + '&body='
          });
          window.embrBridge.log('POSTTRY form -> ' + post1.status + ' ' + (await post1.text()).slice(0, 160));
        } catch (e) { window.embrBridge.log('POSTERR ' + e); }
        try {
          var fk = (document.querySelector('input[name="tumblr_form_key"]') || {}).value || '';
          var wk = window.___formKey || window.formKey || '';
          window.embrBridge.log('FORMKEY input=' + fk.slice(0, 20) + ' window=' + String(wk).slice(0, 20));
          var post2 = await fetch('/api/v2/conversations/messages', {
            method: 'POST',
            credentials: 'include',
            headers: Object.assign({}, h, {
              'Content-Type': 'application/x-www-form-urlencoded',
              'X-CSRF-Token': fk || wk,
              'X-Tumblr-Formkey': fk || wk
            }),
            body: 'participant=magentadogthing.tumblr.com&conversation_id=' + id + '&body='
          });
          window.embrBridge.log('POSTTRY keyed -> ' + post2.status + ' ' + (await post2.text()).slice(0, 160));
        } catch (e) { window.embrBridge.log('POSTERR2 ' + e); }
        for (var path of ['/api/v2/conversations/messages?participant=venus--fire.tumblr.com&conversation_id=' + id]) {
          try {
            var m = await fetch(path, { headers: h, credentials: 'include' });
            var mt = await m.text();
            window.embrBridge.log('MSGTRY ' + path + ' -> ' + m.status + ' ' + mt.slice(0, 120));
            try {
              var mj = JSON.parse(mt);
              var resp = mj.response || {};
              window.embrBridge.log('MSGSHAPE keys=' + Object.keys(resp).join(',') + ' len=' + JSON.stringify(resp).length);
              var msgs2 = resp.messages || [];
              window.embrBridge.log('MSGSHAPE n=' + msgs2.length + ' last=' + JSON.stringify(msgs2.slice(-1)[0] || {}).slice(0, 800));
            } catch (e) {}
          } catch (e) { window.embrBridge.log('MSGERR ' + path + ' ' + e); }
        }
      }
    } catch (e) { window.embrBridge.log('PROBEERR ' + e); }
  })();
  window.__embrProbe = true;
  function report(method, url, body, headers) {
    try {
      var line = 'REQ ' + method + ' ' + url + ' body=' + (body ? String(body).slice(0, 160) : '');
      if (headers) line += ' headers=' + JSON.stringify(headers).slice(0, 200);
      window.embrBridge.log(line);
    } catch (e) {}
  }
  var of = window.fetch;
  window.fetch = function (input, init) {
    try {
      var url = typeof input === 'string' ? input : (input && input.url);
      report((init && init.method) || 'GET', url, init && init.body, init && init.headers);
    } catch (e) {}
    return of.apply(this, arguments);
  };
  var oo = XMLHttpRequest.prototype.open;
  var os = XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.open = function (m, u) {
    this.__embr = { m: m, u: u };
    return oo.apply(this, arguments);
  };
  XMLHttpRequest.prototype.send = function (b) {
    try { if (this.__embr) report(this.__embr.m, this.__embr.u, b, null); } catch (e) {}
    return os.apply(this, arguments);
  };
})();
"""
