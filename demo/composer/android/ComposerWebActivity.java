package me.rerere.rikkahub.ui.views.web;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Toast;

/**
 * M3 Web 输入框样板的 WebView 宿主 —— Java 模板（对应 demo/composer/index.html）。
 *
 * <p>这是「逐步迁移 Java」路线里 WebView 方向的样板：页面本体是
 * Material 3 Web（{@code @material/web}）组件，宿主只负责装载与桥接，
 * 交互结果通过 {@code window.AndroidComposer.send(text)} 回到 Java。
 *
 * <p>接入步骤（本文件不在编译路径里，接入时才需要）：
 * <ol>
 *   <li>把 {@code demo/composer/index.html} 与 {@code demo/composer/vendor/}
 *       复制到 {@code app/src/main/assets/composer/}（vendor 是符号链接，复制时
 *       用 {@code cp -rL} 解引用；页面 importmap 用的是 ./vendor 相对路径，无需改动）。</li>
 *   <li>把本文件复制到 {@code app/src/main/java/me/rerere/rikkahub/ui/views/web/}。</li>
 *   <li>AndroidManifest 注册：
 *       <pre>{@code <activity android:name=".ui.views.web.ComposerWebActivity" android:exported="false" />}</pre></li>
 * </ol>
 *
 * <p>注意：
 * <ul>
 *   <li>页面使用 ES Module 与 import map，需要 WebView（Chromium）≥ 105 的系统；
 *       更老设备请走 androidx.webkit 的 WebViewAssetLoader（https 虚拟域），
 *       或回退到打包后的单文件脚本。</li>
 *   <li>只加载随包自带的 assets 内容，不加载任何远程 URL；JS 桥只暴露带
 *       {@code @JavascriptInterface} 注解的方法。桥的回调在私有线程上执行，
 *       UI 操作必须 {@code post} 回主线程。</li>
 *   <li>状态栏/导航栏设为透明，底栏内边距由页面 {@code env(safe-area-inset-bottom)} 处理。</li>
 * </ul>
 */
public class ComposerWebActivity extends Activity {

    private static final String SAMPLE_URL = "file:///android_asset/composer/index.html";

    private WebView webView;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // 边到边；页面自己处理安全区内边距
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);

        webView = new WebView(this);
        setContentView(webView);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);   // ES module 与 material-color-utilities 需要
        s.setDomStorageEnabled(true);   // M3 组件的状态与缓存
        s.setAllowFileAccess(true);     // file:///android_asset 必需
        s.setAllowContentAccess(false); // 样板不接受 content://

        // 只装载 assets 里的自带页面；桥面仅限下方注解方法
        webView.addJavascriptInterface(new ComposerBridge(), "AndroidComposer");
        webView.loadUrl(SAMPLE_URL);
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    /** 页面桥：window.AndroidComposer.send(text)。回调在桥线程，UI 操作要回主线程。 */
    final class ComposerBridge {
        @JavascriptInterface
        public void send(final String text) {
            if (webView == null) return;
            webView.post(() ->
                    Toast.makeText(ComposerWebActivity.this, "发送：" + text, Toast.LENGTH_SHORT).show());
        }
    }
}
