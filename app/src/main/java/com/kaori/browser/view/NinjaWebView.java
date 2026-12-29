package com.kaori.browser.view;

import static androidx.webkit.WebViewMediaIntegrityApiStatusConfig.WEBVIEW_MEDIA_INTEGRITY_API_DISABLED;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;

import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;
import androidx.webkit.ProxyConfig;
import androidx.webkit.ProxyController;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.UserAgentMetadata;
import androidx.webkit.WebViewFeature;
import androidx.webkit.WebViewMediaIntegrityApiStatusConfig;

import android.util.AttributeSet;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.ImageView;
import android.widget.Toast;

import com.kaori.browser.browser.*;
import com.kaori.browser.R;
import com.kaori.browser.database.FaviconHelper;
import com.kaori.browser.database.Record;
import com.kaori.browser.database.RecordAction;
import com.kaori.browser.unit.BrowserUnit;
import com.kaori.browser.userscript.UserScriptEngine;
import com.kaori.browser.userscript.UserScriptGrantBridge;

import java.net.URISyntaxException;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;

public class NinjaWebView extends WebView implements AlbumController {

    private OnScrollChangeListener onScrollChangeListener;
    private static final int MENU_ID_ASK_AI = 0x00A1;

    public interface SelectionActionListener {
        void onSelectionForAi(String selection);
    }

    private SelectionActionListener selectionActionListener;
    private String selectedTextForAi;

    public NinjaWebView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public NinjaWebView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    public void onScrollChanged(int l, int t, int old_l, int old_t) {
        super.onScrollChanged(l, t, old_l, old_t);
        if (onScrollChangeListener != null) {
            onScrollChangeListener.onScrollChange(t, old_t);
        }
    }

    public void setOnScrollChangeListener(OnScrollChangeListener onScrollChangeListener) {
        this.onScrollChangeListener = onScrollChangeListener;
    }

    public void setSelectionActionListener(SelectionActionListener listener) {
        this.selectionActionListener = listener;
    }

    public boolean isBookmark() {
        return isBookmark;
    }

    public void setIsBookmark(boolean b) {
        isBookmark = b;
    }

    public interface OnScrollChangeListener {
        /**
         * Called when the scroll position of a view changes.
         *
         * @param scrollY    Current vertical scroll origin.
         * @param oldScrollY Previous vertical scroll origin.
         */
        void onScrollChange(int scrollY, int oldScrollY);
    }

    private Context context;
    private boolean desktopMode;
    private boolean desktopModeFromSiteRule;
    private boolean desktopModeBeforeSiteRule;
    private boolean desktopModeSiteRuleOverridden;
    private UserAgentMetadata defaultUserAgentMetadata;
    private boolean userAgentMetadataCaptured;
    private boolean fingerPrintProtection;
    private boolean javaScriptInherited;
    private boolean domStorageInherited;
    private boolean loadImagesInherited;
    private boolean adBlockEnabled;
    private boolean stopped;
    private String oldDomain;
    private boolean isBookmark;
    private AlbumItem album;
    private AlbumController predecessor=null;
    private NinjaWebViewClient webViewClient;
    private NinjaWebChromeClient webChromeClient;
    private NinjaDownloadListener downloadListener;
    private boolean blockNetworkVideo;

    public Boolean isBackPressed;
    public void setIsBackPressed(Boolean isBackPressed) {
        this.isBackPressed = isBackPressed;
    }

    private Javascript javaHosts;
    private DOM DOMHosts;
    private Cookie cookieHosts;
    private Bitmap favicon;
    private SharedPreferences sp;
    private UserScriptGrantBridge userScriptGrantBridge;
    private boolean userScriptBridgeAttached;

    private boolean foreground;
    public boolean isForeground() {
        return foreground;
    }

    private BrowserController browserController = null;
    public UserScriptGrantBridge getUserScriptGrantBridge() {
        return userScriptGrantBridge;
    }

    public BrowserController getBrowserController() {
        return browserController;
    }

    public void setBrowserController(BrowserController browserController) {
        this.browserController = browserController;
        this.album.setBrowserController(browserController);
    }

    public NinjaWebView(Context context) {
        super(context);
        this.context = context;
        this.foreground = false;
        this.desktopMode=false;
        this.isBackPressed = false;

        sp = PreferenceManager.getDefaultSharedPreferences(context);
        this.fingerPrintProtection=sp.getBoolean("sp_fingerPrintProtection",true);
        this.javaScriptInherited =sp.getBoolean("sp_javascript", true);
        this.loadImagesInherited = sp.getBoolean("sp_images",true);
        getSettings().setJavaScriptEnabled(javaScriptInherited);
        this.domStorageInherited =sp.getBoolean("sp_dom", true);
        getSettings().setDomStorageEnabled(domStorageInherited);
        this.adBlockEnabled=sp.getBoolean("sp_ad_block", true);

        this.stopped=false;
        this.oldDomain="";
        this.isBookmark=false;
        this.javaHosts = new Javascript(this.context);
        this.DOMHosts = new DOM(this.context);
        this.cookieHosts = new Cookie(this.context);
        this.userScriptGrantBridge = new UserScriptGrantBridge(this.context, this);
        this.album = new AlbumItem(this.context, this, this.browserController);
        this.webViewClient = new NinjaWebViewClient(this);
        this.webChromeClient = new NinjaWebChromeClient(this);
        this.downloadListener = new NinjaDownloadListener(this.context, this);
        initWebView();
        initAlbum();
    }

    private synchronized void initWebView() {
        setWebViewClient(webViewClient);
        setWebChromeClient(webChromeClient);
        setDownloadListener(downloadListener);
    }

    @SuppressLint("SetJavaScriptEnabled")
    public synchronized void initPreferences(String url) {

        sp = PreferenceManager.getDefaultSharedPreferences(context);
        if (url != null) {
            prepareDesktopModeForUrl(url);
        }
        WebSettings webSettings = getSettings();

        if(WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(webSettings, sp.getBoolean("sp_algo_dark",true));
        }

        if(WebViewFeature.isFeatureSupported(WebViewFeature.WEBVIEW_MEDIA_INTEGRITY_API_STATUS)) {
            WebSettingsCompat.setWebViewMediaIntegrityApiStatus(webSettings, new WebViewMediaIntegrityApiStatusConfig(new WebViewMediaIntegrityApiStatusConfig.Builder(WEBVIEW_MEDIA_INTEGRITY_API_DISABLED)));
        }

        addJavascriptInterface(new JavaScriptInterface(context, this), "NinjaWebViewJS");
        if (!userScriptBridgeAttached) {
            addJavascriptInterface(userScriptGrantBridge, "UserScriptBridge");
            userScriptBridgeAttached = true;
        }
        UserScriptEngine.attach(this);
        captureDefaultUserAgentMetadata(webSettings);
        String userAgent = getUserAgent(desktopMode);
        webSettings.setSafeBrowsingEnabled(true);

        webSettings.setUserAgentString(userAgent);
        applyUserAgentMetadata(webSettings, desktopMode);
        webSettings.setSupportZoom(true);
        webSettings.setBuiltInZoomControls(true);
        webSettings.setDisplayZoomControls(false);
        webSettings.setSupportMultipleWindows(true);
        webViewClient.enableAdBlock(adBlockEnabled);
        webSettings.setTextZoom(Integer.parseInt(Objects.requireNonNull(sp.getString("sp_fontSize", "100"))));

        if (BrowserUnit.isUnmeteredConnection(context)) {webSettings.setBlockNetworkImage(false);}  //in unmetered Networks (usually WIFI) always load images
        else webSettings.setBlockNetworkImage(!loadImagesInherited); //otherwise check setting
        blockNetworkVideo = webSettings.getBlockNetworkImage(); //if images are blocked, videos of any kind are not allowed either

        webSettings.setGeolocationEnabled(sp.getBoolean("sp_location", false));
        webSettings.setMediaPlaybackRequiresUserGesture(!sp.getBoolean("sp_camera", false)); //if Camera is allows this must be false, see NinjaWebChromeClient

        if (sp.getBoolean("sp_autofill", false)) {
            this.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_YES);
        } else {
            this.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        }

        if (url != null) {

            //check if url is a bookmark and apply settings accordingly
            //if one of the previous sites was a bookmark keep settings
            RecordAction action = new RecordAction(context);
            action.open(false);
            List<Record> list = action.listEntries((Activity) context);
            action.close();
            for (Record record:list){
                if (record.getURL().equals(url)){
                    if (record.getDesktopMode() != isDesktopMode()
                            && !desktopModeFromSiteRule) toggleDesktopMode(false);
                    setJavaScript(record.getJavascript());
                    setDomStorage(record.getDomStorage());
                    setIsBookmark(true);
                    setOldDomain(url);
                    break;
                }
            }

            CookieManager manager = CookieManager.getInstance();
            if (cookieHosts.isWhite(url) || sp.getBoolean("sp_cookies", true)) {
                manager.setAcceptCookie(true);
                if (!fingerPrintProtection){  //allow third party cookies if fingerprint protection is off
                    manager.setAcceptThirdPartyCookies(this,true);
                } else {
                    manager.setAcceptThirdPartyCookies(this,false);
                }
                manager.getCookie(url);
            } else {
                manager.setAcceptCookie(false);
                manager.setAcceptThirdPartyCookies(this,false);
            }
            String  domain="";
            try {
                domain = AdBlock.getDomain(url);
            } catch (URISyntaxException e) {
                //do not change setting if staying within same domain
                setJavaScript(javaHosts.isWhite(url) || javaScriptInherited);
                setDomStorage(DOMHosts.isWhite(url) || domStorageInherited);
                e.printStackTrace();
            }

            //do not change setting if staying within same domain
            if (!oldDomain.equals(domain)){
                setJavaScript(javaHosts.isWhite(url) || javaScriptInherited);
                setDomStorage(DOMHosts.isWhite(url) || domStorageInherited);
                setIsBookmark(false);
            }

            setOldDomain(url);
            applyDesktopModeForUrl(url);
        }

        if(sp.getBoolean("userProxy", false)) setProxy(sp.getString("sp_proxy", ""));
    }

    private boolean usesConfiguredDesktopMode(String url) {
        return DesktopSiteRules.matches(url, DesktopSiteRules.getConfiguredSites(sp));
    }

    private void prepareDesktopModeForUrl(String url) {
        if (!desktopModeFromSiteRule || usesConfiguredDesktopMode(url)) {
            return;
        }
        boolean restorePreviousMode = !desktopModeSiteRuleOverridden;
        boolean previousDesktopMode = desktopModeBeforeSiteRule;
        desktopModeFromSiteRule = false;
        desktopModeSiteRuleOverridden = false;
        if (restorePreviousMode) {
            applyDesktopMode(previousDesktopMode);
        }
    }

    private void applyDesktopModeForUrl(String url) {
        if (!usesConfiguredDesktopMode(url)) {
            return;
        }
        if (!desktopModeFromSiteRule) {
            desktopModeBeforeSiteRule = desktopMode;
            desktopModeFromSiteRule = true;
            desktopModeSiteRuleOverridden = false;
        }
        applyDesktopMode(desktopModeSiteRuleOverridden ? desktopMode : true);
    }

    private void setProxy(String rule) {  //e.g. from https://github.com/proxifly/free-proxy-list?tab=readme-ov-file, e.g. "socks4://199.102.104.70:4145"
        if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)){
            ProxyConfig proxyConfig = new ProxyConfig.Builder().addProxyRule(rule).build();
            ProxyController.getInstance().setProxyOverride(proxyConfig, command -> {}, () -> {});
        }

    }

    public void setOldDomain(String url){
        String domain = null;
        try {
            domain = AdBlock.getDomain(url);
        } catch (URISyntaxException e) {
            e.printStackTrace();
        }
        if (domain == null) oldDomain = "";
        else oldDomain = domain;
    }

    public void setJavaScript(boolean value){
        WebSettings webSettings = this.getSettings();
        webSettings.setJavaScriptCanOpenWindowsAutomatically(value);
        webSettings.setJavaScriptEnabled(value);
    }

    public void setJavaScriptInherited(boolean value){  //this method only sets the default value of the tab!
        if (!javaHosts.isWhite(getUrl()) && !isBookmark) javaScriptInherited = value;
    }

    public void setDomStorage(boolean value){
        WebSettings webSettings = this.getSettings();
        webSettings.setDomStorageEnabled(value);
    }

    public void setDomStorageInherited(boolean value){
        if (!DOMHosts.isWhite(getUrl()) && !isBookmark) domStorageInherited = value;
    }

    public void setLoadImagesInherited(boolean value){
        loadImagesInherited = value;
        if (BrowserUnit.isUnmeteredConnection(context)) {getSettings().setBlockNetworkImage(false);}  //in unmetered Networks (usually WIFI) always load images
        else getSettings().setBlockNetworkImage(!loadImagesInherited); //otherwise check setting
        blockNetworkVideo = getSettings().getBlockNetworkImage(); //if images are blocked, videos of any kind are not allowed either
    }

    private synchronized void initAlbum() {
        album.setAlbumTitle(context.getString(R.string.app_name));
        album.setBrowserController(browserController);
    }

    public synchronized HashMap<String, String> getRequestHeaders(String url) {
        HashMap<String, String> requestHeaders = new HashMap<>();
        requestHeaders.put("DNT", "1");
        //  Server-side detection for GlobalPrivacyControl
        requestHeaders.put("Sec-GPC","1");
        if (getUrl()!= null && url.startsWith(BrowserUnit.URL_SCHEME_HTTPS)){
            try {
                if (AdBlock.getDomain(getUrl()).endsWith(AdBlock.getDomain(url)) || AdBlock.getDomain(url).endsWith(AdBlock.getDomain(getUrl()))){
                    requestHeaders.put("Referer", getUrl());  //add Referer when within same domain, parent domain, or subdomain and protocol is https://
                }
            } catch (URISyntaxException ignored) { }
        }
        return requestHeaders;
    }

    @Override
    public synchronized void stopLoading(){
        stopped=true;
        super.stopLoading();
    }

    @Override
    public synchronized void reload(){
        stopped=false;
        super.reload();
    }

    @Override
    public synchronized void loadUrl(String url) {
        Uri requestedUri = Uri.parse(url.trim());
        if (XiaohongshuLinkResolver.isAppLink(requestedUri)) {
            String webUrl = XiaohongshuLinkResolver.resolve(requestedUri);
            if (webUrl == null) {
                return;
            }
            url = webUrl;
        }
        initPreferences(BrowserUnit.queryWrapper(context, url.trim()));
        InputMethodManager imm = (InputMethodManager) this.context.getSystemService(Context.INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(this.getWindowToken(), 0);
        resetFavicon();
        stopped=false;
        if (sp.getBoolean("sp_invidious_redirect", false)) url = BrowserUnit.youtubeRedirect(url,sp.getString("sp_invidious_domain", "yewtu.be"));
        super.loadUrl(BrowserUnit.queryWrapper(context, url.trim()), getRequestHeaders(url));
    }

    @Override
    public View getAlbumView() {
        return album.getAlbumView();
    }

    public void setAlbumTitle(String title, String url) {
        album.setAlbumTitle(title);
        ImageView icon = (ImageView) getAlbumView().findViewById(R.id.faviconView);
        icon.setVisibility(VISIBLE);
        if (getFavicon()!=null) icon.setImageBitmap(getFavicon());
        else icon.setImageResource(R.drawable.icon_image_broken);
        //FaviconHelper.setFavicon(context, getAlbumView(), url, R.id.faviconView, R.drawable.icon_image_broken_light);
    }

    @Override
    public synchronized void activate() {
        requestFocus();
        foreground = true;
        album.activate(this);
    }

    @Override
    public synchronized void deactivate() {
        clearFocus();
        foreground = false;
        album.deactivate(this);
    }

    public synchronized void updateTitle(int progress) {
        if (foreground && !stopped) {
            browserController.updateProgress(progress);
        } else if (foreground) {
            browserController.updateProgress(BrowserUnit.LOADING_STOPPED);
        }
        if (isLoadFinish() && !stopped) {
            browserController.updateAutoComplete();
        }
    }

    public synchronized void updateTitle(String title) {
        album.setAlbumTitle(title);
    }

    public synchronized void updateFavicon () {
        ImageView icon = (ImageView) getAlbumView().findViewById(R.id.faviconView);
        icon.setVisibility(VISIBLE);
        if (getFavicon()!=null) icon.setImageBitmap(getFavicon());
        else icon.setImageResource(R.drawable.icon_image_broken);
    }

    @Override
    public synchronized void destroy() {
        UserScriptEngine.detach(this);
        stopLoading();
        onPause();
        clearHistory();
        setVisibility(GONE);
        removeAllViews();
        super.destroy();
    }

    public boolean isLoadImagesInherited() {return loadImagesInherited;}

    public boolean isLoadFinish() {
        return getProgress() >= BrowserUnit.PROGRESS_MAX;
    }

    public boolean isDesktopMode() {
        return desktopMode;
    }

    public boolean isFingerPrintProtection() {
        return fingerPrintProtection;
    }

    public boolean isAdBlockEnabled() {
        return adBlockEnabled;
    }

    public String getUserAgent(boolean desktopMode) {
        String newUserAgent = WebSettings.getDefaultUserAgent(context);
        if (desktopMode) {
            newUserAgent = toDesktopChromeUserAgent(newUserAgent);
        } else {
            try {
                String mobilePrefix = "Mozilla/5.0 (Linux; Android " + Build.VERSION.RELEASE + ")";
                String prefix = newUserAgent.substring(0, newUserAgent.indexOf(")") + 1);
                newUserAgent = newUserAgent.replace(prefix, mobilePrefix);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }

        String ownUserAgent = sp.getString("sp_userAgent", "");
        if (!ownUserAgent.equals("") && sp.getBoolean("userAgentSwitch", false)
                && !(desktopModeFromSiteRule && desktopMode)) {
            newUserAgent = ownUserAgent;
        }
        return newUserAgent;
    }

    private static String toDesktopChromeUserAgent(String webViewUserAgent) {
        String chromeMarker = "Chrome/";
        int versionStart = webViewUserAgent.indexOf(chromeMarker);
        if (versionStart < 0) {
            return webViewUserAgent;
        }
        versionStart += chromeMarker.length();
        int versionEnd = versionStart;
        while (versionEnd < webViewUserAgent.length()) {
            char character = webViewUserAgent.charAt(versionEnd);
            if ((character < '0' || character > '9') && character != '.') {
                break;
            }
            versionEnd++;
        }
        if (versionEnd == versionStart) {
            return webViewUserAgent;
        }
        String chromeVersion = webViewUserAgent.substring(versionStart, versionEnd);
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"
                + chromeVersion + " Safari/537.36";
    }

    public void toggleDesktopMode(boolean reload) {
        if (desktopModeFromSiteRule) {
            desktopModeSiteRuleOverridden = true;
        }
        applyDesktopMode(!desktopMode);
        if (reload) {
            reload();
        }
    }

    private void applyDesktopMode(boolean enabled) {
        desktopMode = enabled;
        WebSettings settings = getSettings();
        settings.setUserAgentString(getUserAgent(enabled));
        applyUserAgentMetadata(settings, enabled);
        settings.setUseWideViewPort(enabled);
        settings.setSupportZoom(enabled);
        settings.setBuiltInZoomControls(enabled);
        settings.setDisplayZoomControls(false);
        settings.setLoadWithOverviewMode(enabled);
    }

    private void captureDefaultUserAgentMetadata(WebSettings settings) {
        if (userAgentMetadataCaptured
                || !WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
            return;
        }
        defaultUserAgentMetadata = WebSettingsCompat.getUserAgentMetadata(settings);
        userAgentMetadataCaptured = true;
    }

    private void applyUserAgentMetadata(WebSettings settings, boolean desktopMode) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
            return;
        }
        captureDefaultUserAgentMetadata(settings);
        if (defaultUserAgentMetadata == null) {
            return;
        }

        UserAgentMetadata metadata = defaultUserAgentMetadata;
        if (desktopMode) {
            metadata = new UserAgentMetadata.Builder(defaultUserAgentMetadata)
                    .setPlatform("Windows")
                    .setPlatformVersion("10.0.0")
                    .setArchitecture("x86")
                    .setModel("")
                    .setMobile(false)
                    .setBitness(64)
                    .setWow64(false)
                    .build();
        }
        WebSettingsCompat.setUserAgentMetadata(settings, metadata);
    }

    public void toggleAllowFingerprint (boolean reload) {
        fingerPrintProtection = !isFingerPrintProtection();
        if (reload) { reload();}
    }

    public void toggleAdblockEnabled(boolean reload) {
        adBlockEnabled = !isAdBlockEnabled();
        webViewClient.enableAdBlock(adBlockEnabled);
        if (reload) { reload();}
    }

    public void resetFavicon(){this.favicon=null; updateFavicon();}

    public void setFavicon(Bitmap favicon) {
        this.favicon = favicon;
        updateFavicon();
        if (isLoadFinish()) {
            //Save faviconView for existing bookmarks, but only if loading is finished to avoid "wrong" favicons
            FaviconHelper faviconHelper = new FaviconHelper(context);
            RecordAction action = new RecordAction(context);
            action.open(false);
            List<Record> list;
            list = action.listBookmark(context, false, 0);
            action.close();
            for (Record listItem : list) {
                if (listItem.getURL().equals(getUrl())) {
                    if (faviconHelper.getFavicon(listItem.getURL()) == null)
                        faviconHelper.addFavicon(getUrl(), getFavicon());
                }
            }
        }
    }

    @Nullable
    @Override
    public Bitmap getFavicon() {
        return favicon;
    }

    public void setStopped(boolean stopped){this.stopped=stopped;}

    public AlbumController getPredecessor(){ return predecessor;}

    public void setPredecessor(AlbumController predecessor) {
        this.predecessor = predecessor;
    }

    public boolean getBlockNetworkVideo(){ return this.blockNetworkVideo; }

    public String getSettingsBackup(){
        boolean desktopModeForBackup = desktopModeFromSiteRule && !desktopModeSiteRuleOverridden
                ? desktopModeBeforeSiteRule : desktopMode;
        String settings = String.format("%s%s%s%s%s%s%s%s",
                isBookmark ? "1" : "0",
                isAdBlockEnabled() ? "1" : "0",
                isFingerPrintProtection() ? "1" : "0",
                desktopModeForBackup ? "1" : "0",
                getSettings().getDomStorageEnabled() ? "1" : "0",
                domStorageInherited ? "1" : "0",
                getSettings().getJavaScriptEnabled() ? "1" : "0",
                javaScriptInherited ? "1" : "0");
        return settings;
    }

    public void restoreSettings(String settings, String url){
        isBookmark = settings.charAt(0) == '1';
        if (isBookmark) setOldDomain(url);
        adBlockEnabled = settings.charAt(1) == '1';
        fingerPrintProtection = settings.charAt(2) == '1';
        desktopModeFromSiteRule = false;
        desktopModeSiteRuleOverridden = false;
        desktopMode = settings.charAt(3) == '1';
        desktopModeBeforeSiteRule = desktopMode;
        getSettings().setDomStorageEnabled(settings.charAt(4) == '1');
        domStorageInherited = settings.charAt(5) == '1';
        getSettings().setJavaScriptEnabled(settings.charAt(6) == '1');
        javaScriptInherited = settings.charAt(7) == '1';
    }

    @Override
    public ActionMode startActionMode(ActionMode.Callback callback) {
        return super.startActionMode(wrapSelectionCallback(callback));
    }

    @Override
    public ActionMode startActionMode(ActionMode.Callback callback, int type) {
        return super.startActionMode(wrapSelectionCallback(callback), type);
    }

    private ActionMode.Callback wrapSelectionCallback(ActionMode.Callback callback) {
        if (callback == null || callback instanceof SelectionActionModeCallback) {
            return callback;
        }
        return new SelectionActionModeCallback(callback);
    }

    private final class SelectionActionModeCallback extends ActionMode.Callback2 {
        private final ActionMode.Callback delegate;
        private boolean selectionMode;

        SelectionActionModeCallback(ActionMode.Callback delegate) {
            this.delegate = delegate;
        }

        @Override
        public void onGetContentRect(ActionMode mode, View view, Rect outRect) {
            if (delegate instanceof ActionMode.Callback2) {
                ((ActionMode.Callback2) delegate).onGetContentRect(mode, view, outRect);
            } else {
                super.onGetContentRect(mode, view, outRect);
            }
        }

        @Override
        public boolean onCreateActionMode(ActionMode mode, Menu menu) {
            boolean created = delegate.onCreateActionMode(mode, menu);
            if (isSelectionMenu(menu, delegate)) {
                selectionMode = true;
                captureSelectedText();
            }
            if (selectionMode) {
                configureMenu(menu);
                return true;
            }
            return created;
        }

        @Override
        public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
            boolean changed = delegate.onPrepareActionMode(mode, menu);
            if (hasEditableItems(menu)) {
                selectionMode = false;
                menu.removeItem(MENU_ID_ASK_AI);
                return changed;
            }
            if (isSelectionMenu(menu, delegate)) {
                selectionMode = true;
                captureSelectedText();
            }
            if (selectionMode) {
                configureMenu(menu);
                return true;
            }
            return changed;
        }

        @Override
        public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
            if (item.getItemId() == MENU_ID_ASK_AI) {
                String cached = selectedTextForAi;
                if (cached != null && !cached.trim().isEmpty()) {
                    dispatchSelection(mode, cached);
                } else {
                    captureSelectionForAi(mode);
                }
                return true;
            }
            return delegate.onActionItemClicked(mode, item);
        }
        @Override
        public void onDestroyActionMode(ActionMode mode) {
            selectedTextForAi = null;
            delegate.onDestroyActionMode(mode);
        }

    }

    private boolean hasEditableItems(Menu menu) {
        if (menu == null) {
            return false;
        }
        String cut = platformString("cut");
        String paste = platformString("paste");
        for (int i = 0; i < menu.size(); i++) {
            MenuItem item = menu.getItem(i);
            int id = item.getItemId();
            String title = titleOf(item);
            if (id == android.R.id.cut || id == android.R.id.paste
                    || titleEquals(cut, title) || titleEquals(paste, title)) {
                return true;
            }
        }
        return false;
    }

    private boolean isSelectionMenu(Menu menu, ActionMode.Callback callback) {
        if (menu == null || menu.size() == 0) {
            return looksLikeSelection(callback);
        }
        String copy = platformString("copy");
        String selectAll = platformString("selectAll");
        String cut = platformString("cut");
        String paste = platformString("paste");
        boolean hasSelectionItem = false;
        for (int i = 0; i < menu.size(); i++) {
            MenuItem item = menu.getItem(i);
            int id = item.getItemId();
            String title = titleOf(item);
            if (id == android.R.id.cut || id == android.R.id.paste
                    || titleEquals(cut, title) || titleEquals(paste, title)) {
                // Editable text fields keep their normal copy/cut/paste menu.
                return false;
            }
            if (id == android.R.id.copy || id == android.R.id.selectAll
                    || id == android.R.id.shareText
                    || titleEquals(copy, title) || titleEquals(selectAll, title)) {
                hasSelectionItem = true;
            }
        }
        // WebView uses its own resource IDs for the selection toolbar. A menu with
        // several non-editable actions (copy, select all, share, read aloud,
        // translate) is the page-text selection menu.
        return hasSelectionItem || looksLikeSelection(callback) || menu.size() >= 3;
    }

    private String platformString(String name) {
        try {
            int id = getContext().getResources()
                    .getIdentifier(name, "string", "android");
            return id == 0 ? "" : getContext().getString(id).trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static String titleOf(MenuItem item) {
        CharSequence title = item.getTitle();
        return title == null ? "" : title.toString().trim();
    }

    private static boolean titleEquals(String expected, String actual) {
        return expected != null && !expected.isEmpty()
                && expected.equalsIgnoreCase(actual);
    }

    private static boolean looksLikeSelection(ActionMode.Callback callback) {
        if (callback == null) {
            return false;
        }
        String name = callback.getClass().getName().toLowerCase(java.util.Locale.US);
        return name.contains("selection");
    }

    private static void configureMenu(Menu menu) {
        if (menu == null || menu.findItem(MENU_ID_ASK_AI) != null) {
            return;
        }
        MenuItem item = menu.add(Menu.NONE, MENU_ID_ASK_AI, 0,
                R.string.ai_selection_action);
        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS | MenuItem.SHOW_AS_ACTION_WITH_TEXT);
        item.setIcon(R.drawable.icon_ai);
    }

    private void captureSelectedText() {
        evaluateJavascript(
                "(function(){var s=window.getSelection();return s?String(s.toString()):\'\';})()",
                value -> {
                    String text = unwrapJsString(value);
                    if (!text.trim().isEmpty()) {
                        selectedTextForAi = text;
                    }
                });
    }

    private void captureSelectionForAi(ActionMode mode) {
        evaluateJavascript(
                "(function(){var s=window.getSelection();return s?String(s.toString()):\'\';})()",
                value -> {
                    String selection = unwrapJsString(value);
                    if (selection.trim().isEmpty() && selectedTextForAi != null) {
                        selection = selectedTextForAi;
                    }
                    dispatchSelection(mode, selection);
                });
    }

    private void dispatchSelection(ActionMode mode, String selection) {
        selectedTextForAi = null;
        try {
            if (mode != null) {
                mode.finish();
            }
        } catch (Exception ignored) {
        }
        if (selection == null || selection.trim().isEmpty()) {
            Toast.makeText(getContext(), R.string.ai_selection_empty,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        SelectionActionListener listener = selectionActionListener;
        if (listener != null) {
            listener.onSelectionForAi(selection);
        }
    }

    private static String unwrapJsString(String value) {
        if (value == null || "null".equals(value)) {
            return "";
        }
        try {
            Object parsed = new org.json.JSONTokener(value).nextValue();
            return parsed instanceof String ? (String) parsed : "";
        } catch (Exception e) {
            return "";
        }
    }

}
