package com.tyust.course.academic.plugin

import android.app.Application
import android.net.Uri
import com.tyust.course.academic.AcademicSession
import com.tyust.course.academic.AcademicSessionKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class)
class NotificationCapabilityContractTest {
    private lateinit var app: Application

    @Before fun setup() {
        app = RuntimeEnvironment.getApplication()
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @After fun cleanup() = Dispatchers.resetMain()

    private fun manifest(code: Int, postVersion: Int = 2, extraRequires: String = "") = PluginManifest(JSONObject("""{
      "id":"demo.notify","name":"Notify","version":"1.0.0","kind":"native","apiVersion":3,"minAppVersionCode":$code,
      "capabilities":[],"permissions":["notifications","pages"],
      "requires":[{"name":"notifications.post","version":$postVersion}$extraRequires],
      "network":[],"contributes":{"pages":[],"entries":[]}}
    """))

    private fun pkg(code: Int = 136, postVersion: Int = 2, extraRequires: String = "") =
        PluginPackage(manifest(code, postVersion, extraRequires), "", "b".repeat(64), false)

    private fun effect(name: String, input: JSONObject, version: Int = 2) = JSONObject()
        .put("id", "notify-effect").put("capability", name).put("version", version).put("input", input)

    private class FakeNotify : NativePluginInteraction {
        override suspend fun confirm(title: String, message: String) = true
        override suspend fun authenticate(challenge: JSONObject, image: File?) = JSONObject()
        override suspend fun pick(types: Array<String>): Uri? = null
        override suspend fun notificationPermission() = true
        override fun haptic() {}
        override fun navigate(pageId: String, params: JSONObject) {}
        override fun back() {}
    }

    private fun host(code: Int = 136, postVersion: Int = 2, extraRequires: String = "") =
        NativeCapabilityHost(app, pkg(code, postVersion, extraRequires), AcademicSession(AcademicSessionKey("plugin:demo.notify", "default"), "https://school.test"), FakeNotify()) { true }

    private fun postInput(pageId: String? = null): JSONObject = JSONObject()
        .put("id", 7).put("title", "标题").put("body", "正文")
        .also { if (pageId != null) it.put("pageId", pageId) }

    @Test fun cancelIsAnImplementedHostCapability() {
        assertTrue("notifications.cancel" in NativeCapabilityHost.IMPLEMENTED)
    }

    @Test fun deepLinkAndCancelRequireAppOneThreeSix() {
        assertThrows(PluginException::class.java) { PluginPlatformContract.validate(manifest(135)) }
        PluginPlatformContract.validate(manifest(136))
        val cancelManifest = PluginManifest(JSONObject("""{
          "id":"demo.notify","name":"Notify","version":"1.0.0","kind":"native","apiVersion":3,"minAppVersionCode":135,
          "capabilities":[],"permissions":["notifications"],"requires":[{"name":"notifications.cancel","version":1}],
          "network":[],"contributes":{"pages":[],"entries":[]}}
        """))
        assertThrows(PluginException::class.java) { PluginPlatformContract.validate(cancelManifest) }
    }

    @Test fun pageIdRequiresVersionTwoInEffectAndManifest() {
        // 版本 1 调用或未声明 @2 的清单都不能用 pageId。
        assertThrows(PluginException::class.java) { runBlocking { host().execute(effect("notifications.post", postInput("app.grades"), version = 1), NativeFlow(true)) } }
        assertThrows(PluginException::class.java) { runBlocking { host(postVersion = 1).execute(effect("notifications.post", postInput("app.grades"), version = 2), NativeFlow(true)) } }
    }

    @Test fun pageIdRejectsForeignPluginPages() {
        val error = assertThrows(PluginException::class.java) {
            runBlocking { host().execute(effect("notifications.post", postInput("other.plugin/home")), NativeFlow(true)) }
        }
        assertTrue(error.message.orEmpty().contains("通知只能打开"))
    }

    @Test fun builtinPageDeepLinkAndCancelSucceed() = runBlocking {
        val posted = host().execute(effect("notifications.post", postInput("app.grades")), NativeFlow(true))
        assertTrue(posted == JSONObject.NULL)
        val cancelled = host().execute(effect("notifications.cancel", JSONObject().put("id", 7), version = 1), NativeFlow(true))
        assertTrue(cancelled == JSONObject.NULL)
    }

    @Test fun cancelDoesNotNeedDeclaredRequires() = runBlocking {
        // notifications.cancel 只依赖权限声明，不需要 requires 版本协商。
        val posted = host().execute(effect("notifications.post", postInput(), version = 1), NativeFlow(true))
        assertTrue(posted == JSONObject.NULL)
        val cancelled = host().execute(effect("notifications.cancel", JSONObject().put("id", 7), version = 1), NativeFlow(true))
        assertTrue(cancelled == JSONObject.NULL)
    }

}
