package com.example.appfunctions

import android.app.PendingIntent
import android.content.Context
import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionDeclaration
import androidx.appfunctions.AppFunctionInvalidArgumentException
import androidx.appfunctions.AppFunctionSerializable
import androidx.appfunctions.AppFunctionServiceEntryPoint
import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.example.data.GraffitiDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppFunctionsArchitectureTest {

    private lateinit var context: Context
    private lateinit var service: GraffitiAppFunctionService

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        if (com.google.firebase.FirebaseApp.getApps(context).isEmpty()) {
            com.google.firebase.FirebaseApp.initializeApp(
                context,
                com.google.firebase.FirebaseOptions.Builder()
                    .setProjectId("project-graffiti-test")
                    .setApplicationId("1:1234567890:android:abcdef123456")
                    .setApiKey("AIzaSyTestDummyKeyForUnitTestsOnly00000")
                    .build()
            )
        }
        val controller = Robolectric.buildService(GraffitiAppFunctionService::class.java)
        service = controller.create().get()
    }

    @After
    fun tearDown() {
        // Clear Room database off the main thread to respect Room's main-thread guard
        runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            GraffitiDatabase.getDatabase(context).clearAllTables()
        }
    }

    private fun readClassBytes(clazz: Class<*>): String {
        val resourcePath = clazz.name.replace('.', '/') + ".class"
        val bytes = clazz.classLoader?.getResourceAsStream(resourcePath)?.use { it.readBytes() }
            ?: ByteArray(0)
        return String(bytes, Charsets.ISO_8859_1)
    }

    @Test
    fun testSerializableAnnotationsAndSchemaIntegrity() {
        val serializableClasses = listOf(
            GenerateGraffitiDesignParams::class.java,
            GraffitiDesignResult::class.java,
            SuggestTagsParams::class.java,
            GraffitiTagSuggestions::class.java,
            GetSavedCreationsParams::class.java,
            SavedGraffitiItem::class.java,
            SavedCreationsResult::class.java,
            SaveGraffitiParams::class.java,
            SaveGraffitiResult::class.java,
            OpenStudioParams::class.java,
            OpenStudioResult::class.java,
        )

        for (clazz in serializableClasses) {
            // @AppFunctionSerializable has BINARY retention; verify descriptor in compiled classfile
            val classBytesText = readClassBytes(clazz)
            assertTrue(
                "Class ${clazz.simpleName} must carry @AppFunctionSerializable in bytecode",
                classBytesText.contains("Landroidx/appfunctions/AppFunctionSerializable;")
            )
            assertTrue(
                "Class ${clazz.simpleName} must specify isDescribedByKDoc in bytecode",
                classBytesText.contains("isDescribedByKDoc")
            )
        }
    }

    @Test
    fun testServiceEntryPointAnnotation() {
        val baseClazz = BaseGraffitiAppFunctionService::class.java
        val generatedServiceClazz = GraffitiAppFunctionService::class.java
        // @AppFunctionServiceEntryPoint has SOURCE retention and causes KSP to generate GraffitiAppFunctionService
        // extending BaseGraffitiAppFunctionService alongside the XML schema asset.
        assertTrue(
            "KSP-generated GraffitiAppFunctionService must extend BaseGraffitiAppFunctionService",
            baseClazz.isAssignableFrom(generatedServiceClazz)
        )
        assertEquals("GraffitiAppFunctionService", generatedServiceClazz.simpleName)
    }

    @Test
    fun testServiceMethodDeclarations() {
        val clazz = BaseGraffitiAppFunctionService::class.java
        val classBytesText = readClassBytes(clazz)
        assertTrue(
            "BaseGraffitiAppFunctionService must carry @AppFunctionDeclaration in bytecode",
            classBytesText.contains("Landroidx/appfunctions/AppFunctionDeclaration;")
        )
        val methodNames = listOf(
            "generateGraffitiDesign",
            "suggestGraffitiTags",
            "getSavedCreations",
            "saveGraffitiToBlackbook",
            "openGraffitiStudio",
        )

        for (name in methodNames) {
            val method = clazz.methods.firstOrNull { it.name == name }
            assertNotNull("BaseGraffitiAppFunctionService must declare method $name", method)
            assertTrue("Bytecode must include method $name", classBytesText.contains(name))
        }
    }

    @Test
    fun testStringResourceDisplayDescription() {
        val description = context.getString(R.string.app_functions_display_description)
        assertNotNull("app_functions_display_description string resource must be present", description)
        assertTrue("Display description must mention street art or graffiti", description.contains("graffiti", ignoreCase = true))
    }

    @Test
    fun testGenerateGraffitiDesign_blankPromptThrows() = runBlocking {
        try {
            service.generateGraffitiDesign(GenerateGraffitiDesignParams(prompt = "   "))
            fail("Expected AppFunctionInvalidArgumentException for blank prompt")
        } catch (e: AppFunctionInvalidArgumentException) {
            assertTrue("Exception message should mention prompt", e.message?.contains("Prompt") == true)
        }
    }

    @Test
    fun testGenerateGraffitiDesign_validPromptReturnsDesign() = runBlocking {
        val params = GenerateGraffitiDesignParams(
            prompt = "cyberpunk neon glow wholecar",
            tagText = "CYBER",
            preferredStyle = "DON_GRAFFITI"
        )
        val result = service.generateGraffitiDesign(params)

        assertNotNull(result)
        assertEquals("CYBER", result.tagText)
        assertTrue(result.styleTitle.isNotBlank())
        assertTrue(result.description.isNotBlank())
        assertTrue(result.artistAdvice.isNotBlank())
        assertTrue(result.fillColorName.isNotBlank())
        assertTrue(result.outlineColorName.isNotBlank())
        assertNotNull(result.openStudioIntent)
    }

    @Test
    fun testSuggestGraffitiTags_blankThemeThrows() = runBlocking {
        try {
            service.suggestGraffitiTags(SuggestTagsParams(theme = ""))
            fail("Expected AppFunctionInvalidArgumentException for blank theme")
        } catch (e: AppFunctionInvalidArgumentException) {
            assertTrue("Exception message should mention theme", e.message?.contains("Theme") == true)
        }
    }

    @Test
    fun testSuggestGraffitiTags_validThemeReturnsCuratedTags() = runBlocking {
        val params = SuggestTagsParams(theme = "subway", count = 4)
        val result = service.suggestGraffitiTags(params)

        assertNotNull(result)
        assertEquals("subway", result.theme)
        assertEquals(4, result.tags.size)
        for (tag in result.tags) {
            assertTrue("Tag must be uppercase", tag == tag.uppercase())
            assertTrue("Tag must not be blank", tag.isNotBlank())
        }
    }

    @Test
    fun testSaveGraffitiToBlackbook_blankFieldsThrow() = runBlocking {
        try {
            service.saveGraffitiToBlackbook(SaveGraffitiParams(title = "", tagText = "TAG"))
            fail("Expected exception for blank title")
        } catch (e: AppFunctionInvalidArgumentException) {
            // Success
        }

        try {
            service.saveGraffitiToBlackbook(SaveGraffitiParams(title = "Title", tagText = "   "))
            fail("Expected exception for blank tagText")
        } catch (e: AppFunctionInvalidArgumentException) {
            // Success
        }
    }

    @Test
    fun testSaveAndGetSavedCreations_roundTrip() = runBlocking {
        // Save first creation
        val saveParams = SaveGraffitiParams(
            title = "Subway Burner",
            tagText = "METRO",
            fontStyleName = "DON_GRAFFITI",
            wallTypeName = "SUBWAY_CAR",
            hasDrips = true,
            hasSplats = true,
            hasHighlights = true
        )
        val saveResult = service.saveGraffitiToBlackbook(saveParams)

        assertTrue(saveResult.success)
        assertTrue(saveResult.savedId > 0)
        assertEquals("Subway Burner", saveResult.title)
        assertNotNull(saveResult.openIntent)

        // Query creations
        val queryResult = service.getSavedCreations(GetSavedCreationsParams(limit = 10))
        assertEquals(1, queryResult.totalCount)
        assertEquals(1, queryResult.creations.size)

        val item = queryResult.creations.first()
        assertEquals(saveResult.savedId, item.id)
        assertEquals("Subway Burner", item.title)
        assertEquals("METRO", item.text)
        assertTrue(item.hasDrips)
        assertTrue(item.hasSplats)
        assertNotNull(item.viewIntent)

        // Query with matching search filter
        val searchMatch = service.getSavedCreations(GetSavedCreationsParams(searchQuery = "metro"))
        assertEquals(1, searchMatch.creations.size)

        // Query with non-matching search filter
        val searchMismatch = service.getSavedCreations(GetSavedCreationsParams(searchQuery = "nonexistent"))
        assertEquals(0, searchMismatch.creations.size)
    }

    @Test
    fun testOpenGraffitiStudio_withoutTag() = runBlocking {
        val result = service.openGraffitiStudio(OpenStudioParams(tagText = null))
        assertNotNull(result.studioIntent)
        assertTrue(result.launchMessage.contains("canvas", ignoreCase = true))
    }

    @Test
    fun testOpenGraffitiStudio_withTag() = runBlocking {
        val result = service.openGraffitiStudio(OpenStudioParams(tagText = "WILD"))
        assertNotNull(result.studioIntent)
        assertTrue(result.launchMessage.contains("WILD"))
    }
}
