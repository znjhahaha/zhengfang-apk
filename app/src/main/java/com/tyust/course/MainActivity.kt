package com.tyust.course

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Paint
import android.graphics.Picture
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import com.tyust.course.academic.plugin.PluginPages
import com.tyust.course.announcement.AnnouncementManager
import com.tyust.course.academic.plugin.ExtensionCenterContent
import com.tyust.course.academic.plugin.PluginPageRegistry
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.tyust.course.utils.SessionRenewer
import com.tyust.course.utils.RecoveryPhase
import com.tyust.course.ui.system.SessionNoticeViewModel
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tyust.course.ui.system.PageDataViewModel
import com.tyust.course.ui.system.LocalPageDataState
import com.tyust.course.ui.system.NavScrollIntent
import com.tyust.course.ui.system.AppSymbolSpec
import com.tyust.course.ui.system.GlassOverlayHost
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.tyust.course.activation.ActivationManager
import com.tyust.course.activation.ActivationScreen
import com.tyust.course.manager.AppearanceSettingsManager
import com.tyust.course.manager.SmartSelector
import com.tyust.course.manager.UserManager
import com.tyust.course.ui.screen.OnboardingScreen
import com.tyust.course.ui.screen.SchoolAdaptationCompletionReminder
import com.tyust.course.ui.system.CapsuleNavigationBar
import com.tyust.course.ui.system.DialogHost
import com.tyust.course.ui.system.GlassToastHost
import com.tyust.course.ui.system.GlassToaster
import com.tyust.course.ui.system.LocalAppBackdrop
import com.tyust.course.ui.system.drawWallpaperPattern
import com.tyust.course.ui.system.LocalAppOverlayBottomInset
import com.tyust.course.ui.system.LocalDialogHost
import com.tyust.course.ui.system.LocalModalBackdrop
import com.tyust.course.ui.system.LocalFloatingNotice
import com.tyust.course.ui.system.LocalNoticeAnchor
import com.tyust.course.ui.system.NoticeAnchorState
import com.tyust.course.ui.system.LocalControlBackdrop
import com.tyust.course.ui.system.FloatingNotice
import com.tyust.course.ui.system.FloatingNoticeHost
import com.tyust.course.ui.system.PagePadding
import com.tyust.course.ui.system.isBackdropSupported
import com.tyust.course.ui.system.rememberDialogHostState
import com.tyust.course.ui.system.rememberGlassAccessibilityMode
import com.tyust.course.ui.system.glass.glassLensAnchor
import com.tyust.course.ui.system.glass.drawBackdropSource
import androidx.compose.ui.platform.LocalDensity
import com.tyust.course.ui.theme.CourseSelectorTheme
import com.tyust.course.ui.theme.MotionEasing
import com.tyust.course.update.UpdateDialog
import com.tyust.course.update.rememberUpdateState
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.shadow.Shadow
import androidx.compose.ui.platform.LocalContext
import com.tyust.course.ui.system.SystemDialog
import com.tyust.course.ui.system.SystemPrimaryButton
import com.tyust.course.ui.system.SystemSecondaryButton
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import com.tyust.course.manager.StartupPage
import com.tyust.course.ui.system.GlassRecipe
import com.tyust.course.ui.system.glass.drawBlurred

class MainActivity : FragmentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.tyust.course.manager.AppThemeCoordinator.wrapContext(newBase))
    }

    companion object {
        private const val PREFS_NAME = "app_prefs"
        private const val KEY_HAS_SEEN_ONBOARDING = "has_seen_onboarding"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        com.tyust.course.ui.theme.StartupLogoAnimation.install(this)
        super.onCreate(savedInstanceState)
        applyAdaptiveOrientation()

        UserManager.getInstance().init(this)
        PluginPages.refresh()
        PluginPages.accept(intent, restoring = savedInstanceState != null)
        if (savedInstanceState == null) com.tyust.course.schedule.CourseReminderNavigation.accept(intent)
        if (savedInstanceState == null) com.tyust.course.schedule.ScheduleWidgetNavigation.accept(intent)

        val userManager = UserManager.getInstance()
        if (BuildConfig.UI_PREVIEW) {
            userManager.startDemoSession(com.tyust.course.demo.DemoData.school())
        }

        SmartSelector.getInstance().init(this)
        com.tyust.course.network.CourseApiClient.getInstance().init(this)

        if (!userManager.isLoggedIn && !(userManager.hasSavedCookie() && userManager.sessionState.state.value.expired)) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val hasSeenOnboarding = prefs.getBoolean(KEY_HAS_SEEN_ONBOARDING, false)

        setContent {
            CourseSelectorTheme {
                var showOnboarding by remember { mutableStateOf(!hasSeenOnboarding && !userManager.isDemoMode) }
                // 开源版授权检查不会拒绝设备，先呈现真实内容，再完成兼容检查。
                var activationState by remember { mutableIntStateOf(2) }

                LaunchedEffect(Unit) {
                    if (!userManager.isDemoMode) {
                        val activated = ActivationManager.checkActivation(this@MainActivity)
                        if (!activated) activationState = 1
                    }
                }

                when {
                    activationState == 1 -> {
                        ActivationScreen(onActivated = { activationState = 2 })
                    }

                    showOnboarding -> {
                        OnboardingScreen(
                            onFinish = {
                                prefs.edit().putBoolean(KEY_HAS_SEEN_ONBOARDING, true).apply()
                                showOnboarding = false
                            }
                        )
                    }

                    else -> {
                        MainScreen(fragmentActivity = this@MainActivity)
                    }
                }
                com.tyust.course.ui.screen.UsageNotice()
            }
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        PluginPages.accept(intent)
        com.tyust.course.schedule.CourseReminderNavigation.accept(intent)
        com.tyust.course.schedule.ScheduleWidgetNavigation.accept(intent)
    }
    override fun onResume() {
        super.onResume()
        // 从系统设置授权通知、解除渠道屏蔽或重新回到 App 时立即重新评估常驻通知。
        com.tyust.course.schedule.NextClassNotification.update(this)
    }
}

sealed class BottomNavItem(
    val page: StartupPage?,
    val symbol: AppSymbolSpec,
    val route: String = "app.${page?.route}",
    val label: String = page?.label.orEmpty()
) {
    val icon: ImageVector get() = symbol.outline
    object Courses : BottomNavItem(StartupPage.Courses, AppSymbolSpec.Courses)
    object Schedule : BottomNavItem(StartupPage.Schedule, AppSymbolSpec.Schedule)
    object Grab : BottomNavItem(StartupPage.Grab, AppSymbolSpec.Grab)
    object Grades : BottomNavItem(StartupPage.Grades, AppSymbolSpec.Grades)
    object Settings : BottomNavItem(StartupPage.Settings, AppSymbolSpec.Settings)
    class Extension(route: String, label: String) : BottomNavItem(null, AppSymbolSpec.Courses, route, label)

    companion object {
        val entries: List<BottomNavItem> get() = listOf(Courses, Schedule, Grab, Grades, Settings)
    }
}

@Composable
fun MainScreen(fragmentActivity: FragmentActivity) {
    val context = LocalContext.current
    val appWallpaper = com.tyust.course.ui.theme.rememberAppWallpaperStyle()
    val isDemoMode = remember { UserManager.getInstance().isDemoMode }
    val prefs = remember { context.getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE) }
    val pageRevision by PluginPages.revision.collectAsState()
    val registeredPages = remember(pageRevision) { PluginPages.registry.pages() }
    val routes = registeredPages.map { it.id }
    val items = remember(pageRevision) { PluginPages.registry.pinned().mapNotNull { route ->
        BottomNavItem.entries.firstOrNull { it.route == route } ?: PluginPages.registry.page(route)?.let { BottomNavItem.Extension(it.id, it.title) }
    } }
    
    val hasStarred = prefs.getBoolean("has_starred", false)
    val dismissCount = prefs.getInt("star_dismiss_count", 0)
    val shouldShowStarDialog = !isDemoMode && !hasStarred && dismissCount < 3
    var showStarDialog by rememberSaveable { mutableStateOf(false) }
    var startupOverlaysReady by remember { mutableStateOf(false) }
    val announcementFeed by AnnouncementManager.state.collectAsState()
    var announcementClock by remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    var showAnnouncementCenter by rememberSaveable { mutableStateOf(false) }
    var initialAnnouncementId by rememberSaveable { mutableStateOf<String?>(null) }
    val announcementUnread = remember(announcementFeed, announcementClock, UserManager.getInstance().currentSchool?.id) { AnnouncementManager.unreadCount(context) }

    val sessionStore = UserManager.getInstance().sessionState
    val session by sessionStore.state.collectAsState()
    val currentAccountStorageKey = session.token.accountStorageKey
    val surveyModel: com.tyust.course.survey.SurveyViewModel = viewModel()
    val surveyRepository = surveyModel.forAccount(currentAccountStorageKey, UserManager.getInstance().currentSchool?.baseUrl)
    val surveyFeed by surveyRepository.state.collectAsState()
    val surveyVisit by com.tyust.course.survey.SurveyVisitTracker.visit.collectAsState()
    val surveyUsagePreferences by com.tyust.course.usage.UsageStatsManager.preferences.collectAsState()
    var showSurveyCenter by rememberSaveable(currentAccountStorageKey) { mutableStateOf(false) }
    var initialSurveyId by rememberSaveable(currentAccountStorageKey) { mutableStateOf<String?>(null) }
    val accessibility = rememberGlassAccessibilityMode()
    val pageDataViewModel: PageDataViewModel = viewModel()
    val pageData = remember(currentAccountStorageKey) { pageDataViewModel.forAccount(currentAccountStorageKey) }
    // Resolve before creating the motion state so the first frame is already on the chosen page.
    var selectedPage by remember(pageData) {
        pageData.state("navigation.page") {
            PluginPages.registry.startup()
        }
    }
    var pageHistory by remember(pageData) { pageData.state("navigation.history") { emptyList<String>() } }
    var pageParameters by remember(pageData) { pageData.state("navigation.parameters") { emptyMap<String, String>() } }
    fun openPage(route: String) { if (route != selectedPage && PluginPages.registry.page(route) != null) { pageHistory = (pageHistory + selectedPage).takeLast(30); selectedPage = route } }
    fun backPage() { val valid = pageHistory.filter { PluginPages.registry.page(it) != null }; selectedPage = valid.lastOrNull() ?: PluginPages.registry.fallback(); pageHistory = valid.dropLast(1) }
    BackHandler(selectedPage.contains('/') || selectedPage == PluginPageRegistry.SERVICES || items.none { it.route == selectedPage }) { backPage() }
    val selectedTab = routes.indexOf(selectedPage).coerceAtLeast(0)
    val selectedNavigationIndex = items.indexOfFirst { it.route == selectedPage }
    val navigationMotion = com.tyust.course.ui.theme.rememberNavigationMotionState(selectedTab, currentAccountStorageKey + routes.joinToString(), accessibility.reduceMotion)
    val barMotion = com.tyust.course.ui.theme.rememberNavigationMotionState(selectedNavigationIndex, currentAccountStorageKey + items.joinToString { it.route }, accessibility.reduceMotion)
    val pageRequest by PluginPages.requested.collectAsState()
    LaunchedEffect(pageRequest) { pageRequest?.let {
        pageParameters = pageParameters + (it.route to it.params)
        openPage(it.route)
        PluginPages.consume(it)
    } }
    LaunchedEffect(pageRevision, currentAccountStorageKey) {
        if (PluginPages.registry.page(selectedPage) == null) selectedPage = PluginPages.registry.fallback()
        pageHistory = pageHistory.filter { PluginPages.registry.page(it) != null }
    }
    val reminderRequest = com.tyust.course.schedule.CourseReminderNavigation.requestedId
    val widgetRequest = com.tyust.course.schedule.ScheduleWidgetNavigation.requested
    LaunchedEffect(widgetRequest, currentAccountStorageKey) {
        widgetRequest?.let {
            if (com.tyust.course.schedule.ScheduleWidgetNavigation.matchesCurrentAccount(it)) openPage(PluginPageRegistry.SCHEDULE)
            else {
                com.tyust.course.ui.system.GlassToaster.show("这张课表属于其他账号，请刷新桌面组件")
                com.tyust.course.schedule.ScheduleWidgetNavigation.consume()
            }
        }
    }
    LaunchedEffect(reminderRequest, currentAccountStorageKey) {
        if (reminderRequest != null) {
            if (com.tyust.course.schedule.ScheduleReminderScheduler.get(context).findById(reminderRequest) != null) openPage(PluginPageRegistry.SCHEDULE)
            else {
                com.tyust.course.ui.system.GlassToaster.show("这条课程提醒已失效或属于其他账号")
                com.tyust.course.schedule.CourseReminderNavigation.consume()
            }
        }
    }
    val dialogHostState = key(currentAccountStorageKey) { rememberDialogHostState() }
    val density = LocalDensity.current
    val pageTravelPx = with(density) { 8.dp.roundToPx() }
    val updateState = rememberUpdateState()
    val onAnnouncementAction: (AnnouncementManager.Action) -> Unit = { action ->
        showAnnouncementCenter = false
        initialAnnouncementId = null
        if (action.kind == "url" && AnnouncementManager.validPublicUrl(action.target)) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(action.target))) }
                .onFailure { GlassToaster.show("无法打开此链接") }
        } else if (action.kind == "screen") when (action.target) {
            "schedule" -> openPage("app.schedule")
            "grades" -> openPage("app.grades")
            "selection" -> openPage("app.grab")
            "settings" -> openPage("app.settings")
            "services" -> openPage("app.services")
            "plugins" -> context.startActivity(Intent(context, com.tyust.course.academic.plugin.PluginCenterActivity::class.java))
            "feedback" -> com.tyust.course.academic.plugin.PluginFeedback.open(context)
            "updates" -> {
                com.tyust.course.update.UpdateManager.getInstance(context).checkForUpdate(manual = true)
                context.startActivity(Intent(context, com.tyust.course.update.UpdateDownloadActivity::class.java))
            }
            "announcements" -> showAnnouncementCenter = true
        }
    }
    val recovery by SessionRenewer.state.collectAsState()
    val sessionFeedback = session.expiryFeedback == com.tyust.course.manager.RequestFeedback.Interactive
    val isTokenExpired = sessionFeedback && session.expired && recovery.token == session.token && recovery.phase == RecoveryPhase.NeedsLogin
    val isRecovering = sessionFeedback && session.expired && !isTokenExpired
    val noticeModel: SessionNoticeViewModel = viewModel()
    val sessionNotice by noticeModel.notices.state.collectAsState()
    var foreground by remember { mutableStateOf(fragmentActivity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val relogin = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            SessionRenewer.sessionChanged()
            val current = sessionStore.state.value
            if (!current.expired) noticeModel.notices.update(current, needsLogin = false, canPresent = false)
        }
    }
    val beginRelogin: () -> Unit = {
        if (sessionStore.isCurrent(session.token) && sessionStore.state.value.expired) {
            noticeModel.notices.dismiss(session.token)
            relogin.launch(Intent(fragmentActivity, LoginActivity::class.java).apply {
                putExtra("force_relogin", true)
                putExtra(LoginActivity.EXTRA_RETURN_TO_CALLER, true)
            })
        }
    }
    DisposableEffect(fragmentActivity) {
        val observer = LifecycleEventObserver { _, _ ->
            foreground = fragmentActivity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        fragmentActivity.lifecycle.addObserver(observer)
        onDispose { fragmentActivity.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(surveyRepository, foreground, surveyVisit) {
        if (foreground) surveyRepository.refresh()
    }
    LaunchedEffect(foreground) {
        if (foreground) while (true) {
            announcementClock = System.currentTimeMillis()
            AnnouncementManager.refresh()
            delay(60_000)
        }
    }
    LaunchedEffect(session, isTokenExpired, foreground, dialogHostState.hasBlockingSurface) {
        noticeModel.notices.update(session, isTokenExpired, foreground && !dialogHostState.hasBlockingSurface)
    }

    // 底栏滚动最小化：捕获页面内任意滚动的方向（nested scroll 冒泡，页面零改动）
    var navBarMinimized by remember { mutableStateOf(false) }
    val navBarAutoCollapseEnabled = AppearanceSettingsManager.navBarAutoCollapseEnabled
    // API31/32 折射底图的新鲜度。页面内容随滚动移动，底图必须跟着重拍，
    // 否则折射里是启动那一刻的画面。见 GlassLensFreshness 的注释。
    //
    // 其它 API 上是 null：onScroll() 会写一个 mutableIntState，写在滚动的热路径上。
    // 33+ 没有底图要重拍，那份写入没有任何消费者，白烧。
    val lensFreshness = remember {
        if (com.tyust.course.ui.system.glass.isGlassLensApplicable()) {
            com.tyust.course.ui.system.glass.GlassLensFreshness()
        } else {
            null
        }
    }
    val navScrollIntent = remember { NavScrollIntent() }
    val navBarScrollConnection = remember(density, dialogHostState, navBarAutoCollapseEnabled) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (navBarAutoCollapseEnabled && source == NestedScrollSource.UserInput && dialogHostState.currentDialog == null) {
                    if (consumed.y == 0f && available.y > 0f) {
                        navBarMinimized = false
                        navScrollIntent.reset()
                    } else if (kotlin.math.abs(consumed.y) > kotlin.math.abs(consumed.x)) {
                        navScrollIntent.scroll(consumed.y / density.density)?.let { navBarMinimized = it }
                    }
                }
                // 惯性滑行（source == SideEffect）也要算：手指离开后页面还在动
                if (consumed.y != 0f) {
                    lensFreshness?.onScroll()
                }
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(selectedTab, navBarAutoCollapseEnabled) {
        navBarMinimized = false
        navScrollIntent.reset()
    }

    LaunchedEffect(Unit) {
        if (!isDemoMode) {
            withFrameNanos { }
            delay(1_000)
            updateState.checkForUpdate()
        }
    }

    LaunchedEffect(shouldShowStarDialog) {
        withFrameNanos { }
        delay(1_600)
        startupOverlaysReady = true
        if (shouldShowStarDialog) showStarDialog = true
    }

    LaunchedEffect(session.token, session.expired) {
        SessionRenewer.sessionChanged()
        if (session.expired) SessionRenewer.request(session.token)
    }

    DisposableEffect(fragmentActivity, session.token, session.expired, foreground) {
        if (foreground && !isDemoMode && UserManager.getInstance().currentSchool != null && !session.expired) {
            com.tyust.course.utils.CookieWatchdog.start(fragmentActivity)
        }
        onDispose {
            com.tyust.course.utils.CookieWatchdog.stop()
        }
    }

    val updateInfo = updateState.updateInfo()
    SchoolAdaptationCompletionReminder(
        enabled = !isDemoMode && !session.expired && startupOverlaysReady && !showStarDialog && !updateState.showDialog(),
        accountScopeKey = currentAccountStorageKey
    )
    GlassOverlayHost(modifier = Modifier.fillMaxSize()) {
        val useGlass = isBackdropSupported()
        // debug 平铺水印的开关。**它绝不能进任何 backdrop 捕获层**，见文件末尾
        // debugPiracyWatermark 的注释——落在采样层里会让 debug 包的折射永远看起来正常。
        val showPiracyTiles = (
            LocalContext.current.applicationInfo.flags and
                ApplicationInfo.FLAG_DEBUGGABLE
            ) != 0 && !BuildConfig.UI_PREVIEW
        val tokenExpiredNotice = if (isTokenExpired) {
            FloatingNotice(
                message = "需要重新登录",
                actionLabel = "重新登录",
                onClick = beginRelogin
            )
        } else if (isRecovering) {
            FloatingNotice(message = "正在恢复登录状态", actionLabel = "恢复中", onClick = {})
        } else {
            null
        }

        val wallpaperBackdrop = if (useGlass) {
            rememberLayerBackdrop()
        } else {
            null
        }

        // WebView is excluded for the entire navigation overlap, including an outgoing
        // web page. Glass chrome uses wallpaper; no Chromium display lists are replayed.
        val webContentPresent = (navigationMotion.pages.keys.mapNotNull { routes.getOrNull(it) } + selectedPage)
            .any { route -> registeredPages.any { it.id == route && it.renderer == "web" } }
        val capturedPageBackdrop = if (useGlass && !webContentPresent) rememberLayerBackdrop() else null
        val navBarBackdrop = capturedPageBackdrop ?: wallpaperBackdrop

        // 顶栏把底边写进这里，通知覆盖层据此落位，避免压住顶栏按钮
        val noticeAnchorState = remember { NoticeAnchorState() }
        // 内容要避开的底栏高度【由底栏自己算】。原先这里写死 96dp，是照手势条量的；
        // 三键导航下底栏实际 136dp 高，各页列表的末项就有一截藏在栏后面。
        val navBarContentInset = com.tyust.course.ui.system.NavBarMetrics.contentInset()

        // ## API 31/32 的全局折射区域
        //
        // 绝大多数控件（按钮、圆钮、开关、选择器）采样的是 `LocalControlBackdrop`，
        // 而它在这里就是 `wallpaperBackdrop` —— **一层静态壁纸**。所以整个 App
        // 只需要一张底图，一次快照，之后除了换壁纸/换主题都不必重拍。
        //
        // 为什么是全屏一张、而不是每个控件一张：折射会把边缘附近的背景**位移**进来，
        // 采样点会落到控件轮廓之外。底图只有控件那么大时，那些采样点会被 CLAMP 成
        // 边缘像素，屏幕上是一圈拉长的涂抹而不是真实背景。区域必须比控件大。
        //
        // 页面若用自己的 backdrop 覆盖了 LocalControlBackdrop（例如成绩页顶栏的
        // `combined(壁纸, 顶栏玻璃层)`），那一处就必须自己再建一个区域 ——
        // 底图要复现的是**那个控件实际采样的东西**，不是这一层。
        val appLensDensity = LocalDensity.current
        val appLensAnchor = if (wallpaperBackdrop != null) {
            com.tyust.course.ui.system.glass.rememberGlassLensRegion(
                tag = "app",
                // 壁纸不必写进 keys：rememberGlassLensAnchor 自己盯着
                // AppearanceSettingsManager.style（见那边的注释）。写在这里的
                // 后果是组合期读 style，整棵子树跟着订阅壁纸。
                drawSource = { coords ->
                    drawBackdropSource(wallpaperBackdrop, appLensDensity, coords)
                }
            )
        } else {
            null
        }

        // ## 第二张底图：模糊过的
        //
        // 上面那张是**锐利**的，因为按钮/圆钮/选择器在 33+ 上都是 `enableBlur = false`
        // —— 它们的 lens 采的就是没模糊过的背景。
        //
        // 模态面板（弹窗、下拉菜单）不一样，33+ 的管线是 vibrancy → blur → lens，
        // lens 采的是**已经模糊过的**像素。而模糊必须先烤进底图：屏幕上那层 blur
        // 是加在 drawBackdrop 的图层上的，折射已经在它上游画完了，那层 blur 拿不到
        // 任何输入。所以这里单独存一张 6dp 模糊版。
        //
        // 半径取 Modal 档的 6dp。弹窗与下拉菜单读的是同一个 `modal.blurDp`，
        // 所以一张就够；将来若有别的档位要 blur→lens，它得自己再建一张 ——
        // 差一档模糊，折射里的内容就和屏幕上的对不上。
        val modalLensBlurPx = with(appLensDensity) { GlassRecipe.DialogBlurDp.dp.toPx() }
        val modalLensAnchor = if (navBarBackdrop != null) {
            com.tyust.course.ui.system.glass.rememberGlassLensRegion(
                tag = "app-modal",
                keys = arrayOf(selectedTab, session.token, dialogHostState.currentDialog, navBarBackdrop),
                freshness = lensFreshness,
                // 壁纸同上，由锚点自己盯
                drawSource = { coords ->
                    drawBlurred(modalLensBlurPx) {
                        drawBackdropSource(navBarBackdrop, appLensDensity, coords)
                    }
                }
            )
        } else {
            null
        }

        CompositionLocalProvider(
            LocalAppBackdrop provides wallpaperBackdrop,
            LocalControlBackdrop provides wallpaperBackdrop,
            LocalModalBackdrop provides navBarBackdrop,
            LocalAppOverlayBottomInset provides navBarContentInset,
            LocalDialogHost provides dialogHostState,
            LocalPageDataState provides pageData,
            LocalFloatingNotice provides tokenExpiredNotice,
            com.tyust.course.ui.system.LocalRequestSessionRecovery provides { expected ->
                if (sessionStore.isCurrent(expected)) {
                    com.tyust.course.network.CourseApiClient.getInstance().notifyCookieExpired(expected)
                    if (sessionStore.state.value.expired && recovery.token == expected && recovery.phase == RecoveryPhase.NeedsLogin)
                        noticeModel.notices.request(expected)
                }
            },
            LocalNoticeAnchor provides noticeAnchorState,
            com.tyust.course.ui.system.glass.LocalPageGlassFreshness provides lensFreshness,
            com.tyust.course.ui.system.glass.LocalGlassLensAnchor provides appLensAnchor,
            com.tyust.course.ui.system.glass.LocalGlassLensModalAnchor provides modalLensAnchor
        ) {
            Box(
                modifier = Modifier.fillMaxSize().then(
                    if (capturedPageBackdrop != null) Modifier.layerBackdrop(capturedPageBackdrop)
                    else Modifier
                ).then(
                    // 全局折射区域的取景框：全屏。控件的采样点会跑到自己轮廓之外，
                    // 底图必须比控件大，否则边缘会被 CLAMP 成一圈涂抹。
                    //
                    // **两张底图都要挂**。只挂一张时，另一张的 coordinates 永远是
                    // null，`ensureSource()` 直接返回 null，折射一个像素都不画；
                    // 而调用方的 `onDrawBackdrop` 已经因为"锚点非 null"把正常的背景
                    // 绘制让掉了 —— 屏幕上是**整块面板消失**，只剩文字和按钮浮在
                    // 页面上。弹窗上实拍过一次，就是这个原因。
                    Modifier
                        .glassLensAnchor(appLensAnchor)
                        .glassLensAnchor(modalLensAnchor)
                )
            ) {
            if (useGlass && wallpaperBackdrop != null) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .layerBackdrop(wallpaperBackdrop)
                ) {
                    // 在绘制 lambda 内部再读一次 state：图片壁纸的位图是异步解码的，
                    // 只读外面那份快照的话，位图到位时这一层不会重绘。
                    drawWallpaperPattern(appWallpaper)
                }
            } else {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    // 无玻璃分支也画完整壁纸。这里原先只填 baseColor，于是关掉液态玻璃
                    // （或在 API 31 以下）用户自己传的图片壁纸会整张消失，只剩一块纯色。
                    // drawWallpaperPattern 是纯 Canvas 绘制，不依赖 backdrop。
                    // 微纹理关掉：它唯一的作用是给折射提供可弯曲的高频内容，这条路径没有折射。
                    drawWallpaperPattern(
                        appWallpaper,
                        microTexture = false
                    )
                }
            }

            Column(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .nestedScroll(navBarScrollConnection)
                    ) {
                        key(currentAccountStorageKey) {
                            val savedPages = rememberSaveableStateHolder()
                            com.tyust.course.ui.theme.NavigationPages(navigationMotion,
                                modifier = Modifier.fillMaxSize().graphicsLayer {
                                    translationX = -6.dp.toPx() * dialogHostState.pageProgress
                                    val entry = com.tyust.course.ui.theme.StartupLogoAnimation.contentProgress
                                    translationY = (1f - entry) * 16.dp.toPx()
                                    alpha = (1f - 0.03f * dialogHostState.pageProgress) * entry
                                }
                            ) { page ->
                              val route = routes.getOrElse(page) { PluginPages.registry.fallback() }
                              val academicPage = route in setOf("app.courses", "app.grab", "app.grades", "app.schedule")
                              savedPages.SaveableStateProvider(route) {
                                 com.tyust.course.ui.system.InitialPageLoad(
                                    // Local settings/service pages need no provider preparation.
                                    // Preference writes must not tear down their dialog or scroll state.
                                    key = com.tyust.course.schedule.schedulePageEntryKey(route, currentAccountStorageKey, session.token.toString(), if (academicPage) pageRevision else 0L),
                                    title = registeredPages.firstOrNull { it.id == route }?.title.orEmpty(),
                                    active = selectedPage == route,
                                    transitionFinished = navigationMotion.transitionFinished,
                                    route = route,
                                    awaitContent = route in setOf("app.courses", "app.grades", "app.schedule"),
                                    prepare = {
                                        if (!isDemoMode && academicPage) UserManager.getInstance().currentSchool?.let { school ->
                                            // Resolve and hash immutable generic protocol material off the UI thread.
                                            com.tyust.course.academic.plugin.AcademicProviderRegistry.operationProvider(school, when (route) {
                                                "app.grades" -> "study.grades"
                                                "app.schedule" -> "study.schedule"
                                                else -> "selection.courses"
                                            })
                                        }
                                    }
                                ) {
                                com.tyust.course.academic.plugin.ServiceExtensionHost(when (route) { "app.courses" -> "home"; "app.schedule" -> "schedule"; "app.grades" -> "grades"; else -> null }) {
                                when (route) {
                                    "app.courses" -> com.tyust.course.ui.route.CourseListRoute(isActive = selectedPage == route)
                                    "app.schedule" -> com.tyust.course.ui.route.ScheduleRoute(isActive = selectedPage == route)
                                    "app.grab" -> com.tyust.course.ui.route.GrabProRoute()
                                    "app.grades" -> com.tyust.course.ui.route.GradesRoute(isActive = selectedPage == route)
                                    "app.settings" -> com.tyust.course.ui.route.SettingsRoute(
                                        onSurveyCenter = { initialSurveyId = null; showSurveyCenter = true },
                                        surveyUnreadCount = surveyFeed.unreadCount(System.currentTimeMillis()),
                                        onAnnouncementCenter = { initialAnnouncementId = null; showAnnouncementCenter = true },
                                        announcementUnreadCount = announcementUnread
                                    )
                                    "app.services" -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                                        com.tyust.course.academic.plugin.ExtensionCenterContent(onOpen = { openPage(it) })
                                    }
                                    else -> Box(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = com.tyust.course.ui.system.LocalAppOverlayBottomInset.current)) {
                                        com.tyust.course.academic.plugin.PluginPageContent(route, onNavigate = { next, params -> pageParameters = pageParameters + (next to params.toString()); openPage(next) }, onBack = { backPage() }, params = org.json.JSONObject(pageParameters[route] ?: "{}"))
                                    }
                                }
                                }
                                }
                              }
                            }
                        }
                    }
                }

            AppBuildWatermarks()
            } // 关闭 navBarBackdrop 捕获层

            // 底栏位于捕获层外，避免采样源包含底栏自身。
            CompositionLocalProvider(com.tyust.course.ui.theme.LocalNavigationMotion provides barMotion) {
            CapsuleNavigationBar(
                items = items,
                selectedTab = selectedNavigationIndex,
                onTabSelect = { targetTab ->
                    items.getOrNull(targetTab)?.let { openPage(it.route) }
                },
                minimized = navBarAutoCollapseEnabled && navBarMinimized,
                onExpandRequest = { navBarMinimized = false },
                backdrop = navBarBackdrop,
                lensFreshness = lensFreshness,
                modifier = Modifier.align(Alignment.BottomCenter).graphicsLayer {
                    val entry = ((com.tyust.course.ui.theme.StartupLogoAnimation.contentProgress - 0.15f) / 0.85f).coerceIn(0f, 1f)
                    alpha = entry
                    translationY = (1f - entry) * 12.dp.toPx()
                }
            )
            }

            // 全局玻璃 Toast：悬浮在底栏上方
            GlassToastHost(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = navBarContentInset + if (selectedPage == "app.grab")
                        com.tyust.course.ui.system.TaskControlsReservedHeight + 12.dp else 12.dp)
            )

            DialogHost(
                state = dialogHostState,
                modifier = Modifier.fillMaxSize()
            )
            if (showSurveyCenter) {
                key(currentAccountStorageKey) {
                    com.tyust.course.ui.system.GlassSubpage(onDismiss = { showSurveyCenter = false; initialSurveyId = null }) { close ->
                        com.tyust.course.ui.route.SurveyCenterRoute(surveyRepository, onBack = close, initialSurveyId = initialSurveyId)
                    }
                }
            }
            com.tyust.course.ui.screen.SurveyReminder(
                repository = surveyRepository,
                canPresent = startupOverlaysReady && !session.expired && !showStarDialog && !updateState.showDialog() &&
                    !dialogHostState.hasBlockingSurfaceExcept("survey-reminder") && !showSurveyCenter && !showAnnouncementCenter && selectedPage != "app.grab" &&
                    (surveyUsagePreferences.noticeSeen || isDemoMode),
                foreground = foreground,
                onOpen = { id -> initialSurveyId = id; showSurveyCenter = true }
            )
            if (showAnnouncementCenter) {
                com.tyust.course.ui.system.GlassSubpage(onDismiss = { showAnnouncementCenter = false; initialAnnouncementId = null }) { close ->
                    com.tyust.course.announcement.AnnouncementHistoryScreen(onBack = close, onAction = onAnnouncementAction, initialAnnouncementId = initialAnnouncementId)
                }
            }
            com.tyust.course.announcement.AnnouncementReminder(
                canPresent = startupOverlaysReady && !session.expired && !showStarDialog && !updateState.showDialog() &&
                    !dialogHostState.hasBlockingSurfaceExcept("app-announcement") && !showSurveyCenter && !showAnnouncementCenter && selectedPage != "app.grab" &&
                    (surveyUsagePreferences.noticeSeen || isDemoMode),
                foreground = foreground,
                onOpen = { id -> initialAnnouncementId = id; showAnnouncementCenter = true },
                onAction = onAnnouncementAction
            )

            if (!session.expired && updateState.showDialog()) {
                UpdateDialog(onDismiss = { updateState.dismiss() })
            }

            if (sessionNotice.token == session.token && sessionNotice.visible && isTokenExpired) {
                key(session.token) {
                    com.tyust.course.ui.system.SessionExpiryPrompt(
                        hasCachedContent = pageData.hasCachedContent,
                        onLater = { noticeModel.notices.dismiss(session.token) },
                        onLogin = {
                            if (sessionStore.isCurrent(session.token) && sessionStore.state.value.expired) beginRelogin()
                        }
                    )
                }
            }

            // 悬浮玻璃通知：叠加在正文之上，落点由顶栏上报的底边决定，不压顶栏操作
            FloatingNoticeHost(modifier = Modifier.fillMaxSize())

            // debug 平铺水印：必须是这一层——所有 backdrop 捕获层之外、所有内容之上。
            // 盖在最上层对防倒卖只有好处（更难去掉），同时保证它不会被任何玻璃采样到。
            if (showPiracyTiles) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .debugPiracyWatermark(true)
                )
            }

            if (!session.expired && showStarDialog && !updateState.showDialog()) {
                val dialogTitle = when (dismissCount) {
                    0 -> "在 GitHub 上支持这个项目"
                    1 -> "一个 Star，就是最好的反馈"
                    else -> "最后一次邀请"
                }

                val dialogText = when (dismissCount) {
                    0 -> "感谢使用教务助手。\n\n如果它帮到了你，欢迎去 GitHub 仓库点一个 Star，支持项目继续维护。"
                    1 -> "我们仍在持续优化体验。\n\n如果这个应用对你有用，花几秒钟给仓库点个 Star，就是对作者最好的支持。"
                    else -> "这是最后一次提示。\n\n如果你愿意，欢迎去 GitHub 留下一个 Star；无论如何，都感谢你的使用。"
                }

                // 走 DialogHost portal（同窗口渲染），玻璃采样与按钮显示才正确
                SystemDialog(
                    onDismissRequest = {}, // 点击外部或按返回键不响应，防止误触
                    title = {
                        Text(
                            text = dialogTitle,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    },
                    dismissButton = {
                        SystemSecondaryButton(
                            text = "暂不",
                            onClick = {
                                showStarDialog = false
                                prefs.edit().putInt("star_dismiss_count", dismissCount + 1).apply()
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    confirmButton = {
                        SystemPrimaryButton(
                            text = "去点 Star",
                            onClick = {
                                showStarDialog = false
                                prefs.edit().putBoolean("has_starred", true).apply()
                                try {
                                    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/znjhahaha/zhengfang-apk.git")).apply {
                                        flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                                    }
                                    context.startActivity(intent)
                                } catch (e: Exception) {
                                    android.widget.Toast.makeText(context, "无法打开浏览器", android.widget.Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                ) {
                    Text(
                        text = dialogText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 20.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxScope.AppBuildWatermarks() {
    Text(
        text = "开源版 · 请勿商用",
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 12.dp, bottom = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
        fontSize = 10.sp,
        fontWeight = FontWeight.Medium
    )
    // debug 的平铺水印不在这里画：这一层仍然在 navBarBackdrop 捕获层内部，
    // 底栏与弹窗会把它采样进去。它画在外层 Box 的最后一个孩子里，见那处注释。
}

/** 平铺水印避开底栏区域的底部内缩。原先由外层 Box 的 bottom padding 承担。 */
private val PiracyWatermarkBottomInset = 88.dp

/**
 * debug 防倒卖水印缓存为 Picture；每次重绘只回放一次绘制记录。
 *
 * ## 它为什么绝对不能进 backdrop 捕获层
 *
 * 这 35 段 −28° 的红色斜排文字是一张**高对比标靶**。它曾经挂在壁纸 Canvas 的
 * `.layerBackdrop(wallpaperBackdrop)` 之后，于是落在被采样的图层里面：
 * 玻璃一折射它，笔画立刻弯得清清楚楚——**debug 包因此永远显得折射正常**。
 * 而 release 不画它，玻璃只能去折射「底色 + 几个大半径径向渐变」那种极低频的壁纸，
 * 位移一片均匀颜色采回来还是同一个颜色，于是全 App 看起来只剩一层扁平磨砂。
 *
 * 「debug 正常 / release 不正常」这个现象的全部来源就是这一层，两个包的玻璃管线完全一致。
 * 现在它画在所有捕获层之外、所有内容之上，debug 与 release 的观感因此等价——
 * 在 debug 包上看到的就是用户装 release 会看到的。
 *
 * 折射的验收标靶改由壁纸自己的微纹理承担（见 `WallpaperRenderer.drawWallpaperMicroTexture`），
 * 那一层两个构建都有。
 */
private fun Modifier.debugPiracyWatermark(enabled: Boolean): Modifier {
    if (!enabled) return this
    return drawWithCache {
        val picture = Picture()
        val recordingCanvas = picture.beginRecording(
            size.width.roundToInt().coerceAtLeast(1),
            size.height.roundToInt().coerceAtLeast(1)
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 54f
            color = android.graphics.Color.argb(64, 199, 58, 47)
            textAlign = Paint.Align.CENTER
        }
        val centerX = size.width / 2f
        val centerY = (size.height - PiracyWatermarkBottomInset.toPx()) / 2f
        recordingCanvas.save()
        recordingCanvas.rotate(-28f, centerX, centerY)
        for (i in -2..2) {
            for (j in -3..3) {
                recordingCanvas.drawText(
                    "开源版 / 严禁倒卖",
                    centerX + (i * 560f),
                    centerY + (j * 620f),
                    paint
                )
            }
        }
        recordingCanvas.restore()
        picture.endRecording()

        onDrawWithContent {
            drawContent()
            drawContext.canvas.nativeCanvas.drawPicture(picture)
        }
    }
}
