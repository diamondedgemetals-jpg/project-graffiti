package com.example.e2e

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.example.data.GraffitiDatabase
import com.example.data.SavedGraffiti
import com.example.model.GraffitiConfig
import com.example.model.GraffitiFontStyle
import com.example.model.GraffitiPalettes
import com.example.model.MascotCharacter
import com.example.model.WallType
import org.w3c.dom.Document
import java.io.File
import java.io.FileInputStream
import java.io.StringReader
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.xpath.XPathConstants
import javax.xml.xpath.XPathFactory
import org.w3c.dom.NodeList

/**
 * End-to-End Test Harness for Project Graffiti (Release 10922 / 3.17.8).
 * Provides requirement-driven fixtures, state isolation, specification parsers,
 * and contract reflection bridges for Tiers 1-4.
 */
object E2ETestHarness {

    val context: Context
        get() = ApplicationProvider.getApplicationContext()

    fun getTestPrefs(): SharedPreferences {
        return context.getSharedPreferences("test_graffiti_prefs_${System.currentTimeMillis()}", Context.MODE_PRIVATE)
    }

    fun cleanPrefs(prefs: SharedPreferences) {
        prefs.edit().clear().commit()
    }

    // --- Project File Paths ---
    val projectRootDir: File by lazy {
        var dir = File(".").canonicalFile
        while (dir != null && !File(dir, "settings.gradle.kts").exists() && !File(dir, "PROJECT.md").exists()) {
            dir = dir.parentFile
        }
        dir ?: File(".")
    }

    val androidManifestFile: File by lazy {
        File(projectRootDir, "app/src/main/AndroidManifest.xml")
    }

    val keystorePropertiesFile: File by lazy {
        File(projectRootDir, "keystore.properties")
    }

    val appBuildGradleFile: File by lazy {
        File(projectRootDir, "app/build.gradle.kts")
    }

    val appAdsTxtFile: File by lazy {
        File(projectRootDir, "app-ads.txt")
    }

    val appMetadataXmlFile: File by lazy {
        File(projectRootDir, "app/src/main/res/xml/app_metadata.xml")
    }

    val proSubscriptionDialogFile: File by lazy {
        File(projectRootDir, "app/src/main/java/com/example/ui/components/ProSubscriptionDialog.kt")
    }

    val exportDialogFile: File by lazy {
        File(projectRootDir, "app/src/main/java/com/example/ui/components/ExportDialog.kt")
    }

    val adFreeInfoDialogFile: File by lazy {
        File(projectRootDir, "app/src/main/java/com/example/ui/components/AdFreeInfoDialog.kt")
    }

    val nanoBananaStudioPageFile: File by lazy {
        File(projectRootDir, "app/src/main/java/com/example/ui/components/NanoBananaAiStudioPage.kt")
    }

    val releaseUploadKeystoreFile: File by lazy {
        File(projectRootDir, "project-graffiti-upload.jks")
    }

    // --- XML Parsing Helpers ---
    fun parseXml(file: File): Document {
        require(file.exists()) { "File not found: ${file.absolutePath}" }
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        val builder = factory.newDocumentBuilder()
        return builder.parse(file)
    }

    fun resolveAdMobAppId(rawManifestValue: String?): String {
        if (rawManifestValue == null) return ""
        if (rawManifestValue != "\${admobAppId}") return rawManifestValue
        val props = loadProperties(keystorePropertiesFile)
        val fromProps = props.getProperty("admobAppId")
        if (!fromProps.isNullOrBlank()) return fromProps
        val gradleText = if (appBuildGradleFile.exists()) appBuildGradleFile.readText() else ""
        val match = Regex("""ca-app-pub-\d+~\d+""").find(gradleText)
        return match?.value ?: rawManifestValue
    }

    fun queryXmlNodes(doc: Document, expression: String): NodeList {
        val normalized = expression.replace(Regex("""@android:([A-Za-z0-9_]+)"""), "@*[name()='android:$1']")
        val xpath = XPathFactory.newInstance().newXPath()
        return xpath.evaluate(normalized, doc, XPathConstants.NODESET) as NodeList
    }

    fun queryXmlString(doc: Document, expression: String): String {
        val xpath = XPathFactory.newInstance().newXPath()
        return xpath.evaluate(expression, doc, XPathConstants.STRING) as String
    }

    // --- Properties Parsing Helpers ---
    fun loadProperties(file: File): Properties {
        val props = Properties()
        if (file.exists()) {
            FileInputStream(file).use { props.load(it) }
        }
        return props
    }

    // --- Test Data Builders ---
    fun createSampleSavedGraffiti(
        id: Long = 0L,
        title: String = "Test Wildstyle",
        text: String = "GRAFFITI",
        fontStyle: String = GraffitiFontStyle.DON_GRAFFITI.name,
        wallType: String = WallType.RED_BRICK.name
    ): SavedGraffiti {
        val config = GraffitiConfig(text = text)
        val entity = SavedGraffiti.fromConfig(title, config)
        return entity.copy(id = id)
    }
}
