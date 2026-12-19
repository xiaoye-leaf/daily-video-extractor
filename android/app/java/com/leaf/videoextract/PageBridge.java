package com.leaf.videoextract;

import android.os.Handler;
import android.os.Looper;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

/**
 * 在 WebView 里让页面自己去请求（签名由页面 JS 完成），我们只负责把响应正文截下来。
 * 抖音 aweme/detail、快手 graphql 都靠这条路。
 */
final class PageBridge {

    interface Listener {
        /** 返回 true 表示已取到需要的数据，可以停止；false 则继续等下一个响应。 */
        boolean onJson(String body);

        void onLog(String message);

        void onFail(String message);
    }

    private static final long POLL_INTERVAL = 700L;
    private static final long TIMEOUT = 25000L;

    private static final String HOOK =
            "(function(){if(window.__vxHook)return;window.__vxHook=1;window.__vxBuf=[];"
            + "function log(s){try{console.log('[vx] '+s);}catch(e){}}"
            + "function push(u,t,m,st){try{if(m==='OPTIONS')return;if(st>=400){if(u.indexOf(\"%s\")>=0)window.__vxBuf.push('__vxStatus:'+st);return;}if(!t||t.length<200)return;"
            + "if(u.indexOf(\"%s\")<0)return;log('hit '+u);window.__vxBuf.push(t);}catch(e){}}"
            + "var of=window.fetch;if(of){window.fetch=function(i,o){var u=(typeof i==='string')?i:(i&&i.url)||'';"
            + "log('fetch '+u);var m=(o&&o.method)||'GET';"
            + "return of.apply(this,arguments).then(function(r){try{r.clone().text().then(function(t){push(u,t,m,r.status);});}catch(e){}return r;});};}"
            + "var OX=window.XMLHttpRequest;window.XMLHttpRequest=function(){var x=new OX(),u='',m='GET';"
            + "var op=x.open;x.open=function(mm,url){m=(mm||'GET').toUpperCase();u=url||'';log('xhr '+m+' '+u);return op.apply(x,arguments);};"
            + "x.addEventListener('load',function(){try{var t='';var rt=x.responseType;"
            + "if(rt===''||rt==='text'){t=x.responseText;}"
            + "else if(rt==='json'&&x.response){t=JSON.stringify(x.response);}"
            + "else{return;}log('res '+m+' '+x.status+' len='+t.length+' '+u.substring(0,70));push(u,t,m,x.status);}catch(e){}});return x;};"
            + "log('hooked');"
            + "window.__vxTake=function(){var b=window.__vxBuf.shift();return b||'';};"
            + "})();";

    /** 页面渲染完成后直接读 DOM，绕开被风控的详情接口。 */
    private static final String DOM_JS =
            "(function(){var out={title:'',images:[],video:''};try{"
            + "var t=document.title||'';out.title=t.replace(/\\s*-\\s*(抖音|快手|哔哩哔哩)\\s*$/,'').trim();"
            + "function meta(p){var m=document.querySelector('meta[property=\\''+p+'\\'']')||"
            + "document.querySelector('meta[name=\\''+p+'\\'']');return m?(m.content||''):'';}"
            + "out.video=meta('og:video')||meta('og:video:url')||meta('og:video:secure_url')||'';"
            + "var cov=meta('og:image')||meta('og:image:url');if(cov){out.images.push(cov);}"
            + "var vs=document.querySelectorAll('video');"
            + "for(var k=0;k<vs.length;k++){var srcV=vs[k].currentSrc||vs[k].src||'';"
            + "if(!out.video&&srcV&&srcV.indexOf('blob:')!==0){out.video=srcV;}"
            + "var p2=vs[k].poster||'';if(p2&&out.images.indexOf(p2)<0){out.images.push(p2);}}"
            + "var list=document.querySelectorAll('img');"
            + "for(var i=0;i<list.length;i++){var el=list[i];"
            + "var s=el.currentSrc||el.src||el.getAttribute('data-src')||'';"
            + "if(!s){continue;}"
            + "if(s.indexOf('data:')===0||s.indexOf('blob:')===0){continue;}"
            + "if((el.naturalWidth||0)<300||(el.naturalHeight||0)<300){continue;}"
            + "if(out.images.indexOf(s)<0){out.images.push(s);}}}catch(e){}"
            + "return JSON.stringify(out);})()";

    private final WebView web;
    private final String pattern;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean done = false;
    private long startedAt = 0L;

    private PageBridge(WebView web, String pattern, Listener listener) {
        this.web = web;
        this.pattern = pattern;
        this.listener = listener;
    }

    static void run(WebView web, String url, String pattern, Listener listener) {
        new PageBridge(web, pattern, listener).start(url);
    }

    static void run(WebView web, String url, String pattern, String userAgent,
                    Listener listener) {
        if (web != null && userAgent != null && !userAgent.isEmpty()) {
            web.getSettings().setUserAgentString(userAgent);
        }
        new PageBridge(web, pattern, listener).start(url);
    }

    private void start(String url) {
        startedAt = System.currentTimeMillis();
        Capture.prepare(web);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String address, android.graphics.Bitmap icon) {
                inject(view);
            }

            @Override
            public void onPageFinished(WebView view, String address) {
                inject(view);
                listener.onLog("页面已加载，等待接口数据…");
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        pushDom();
                    }
                }, 3500L);
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        pushDom();
                    }
                }, 8000L);
            }
        });
        web.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override
            public boolean onConsoleMessage(android.webkit.ConsoleMessage message) {
                android.util.Log.i("VX", message.message());
                return true;
            }
        });
        web.loadUrl(url);
        handler.postDelayed(tick, POLL_INTERVAL);
    }

    private void pushDom() {
        if (done) {
            return;
        }
        try {
            web.evaluateJavascript(
                    "window.__vxBuf=window.__vxBuf||[];window.__vxBuf.push('__vxDom:'+("
                            + DOM_JS + "));", null);
        } catch (Exception ignored) {
        }
    }

    private void inject(WebView view) {
        try {
            String script = String.format(HOOK, pattern, pattern);
            view.evaluateJavascript(script, null);
        } catch (Exception ignored) {
        }
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (done) {
                return;
            }
            if (System.currentTimeMillis() - startedAt > TIMEOUT) {
                done = true;
                listener.onFail("页面接口一直没有返回数据");
                return;
            }
            try {
                web.evaluateJavascript(
                        "(function(){try{return window.__vxTake?window.__vxTake():'';}catch(e){return '';}})()",
                        new android.webkit.ValueCallback<String>() {
                            @Override
                            public void onReceiveValue(String value) {
                                handle(value);
                            }
                        });
            } catch (Exception ignored) {
            }
            if (!done) {
                handler.postDelayed(this, POLL_INTERVAL);
            }
        }
    };

    private void handle(String value) {
        if (done || value == null) {
            return;
        }
        String body = unquote(value);
        if (body == null) {
            return;
        }
        if (body.length() < 32 && !body.startsWith("__vxStatus:")) {
            return;
        }
        if (listener.onJson(body)) {
            done = true;
            handler.removeCallbacks(tick);
        }
    }

    private static String unquote(String value) {
        String text = value.trim();
        if (text.isEmpty() || "null".equals(text) || "\"\"".equals(text)) {
            return null;
        }
        if (text.charAt(0) == '"') {
            try {
                return new JSONObject("{\"v\":" + text + "}").getString("v");
            } catch (Exception error) {
                return null;
            }
        }
        return text;
    }
}
