package com.rovr.mods

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ModsTest {
    private lateinit var temp: File
    private lateinit var manager: ModManager

    @Before
    fun setUp() {
        temp = File.createTempFile("rovr", "mods").apply { delete(); mkdirs() }
        manager = newManager()
    }

    @After
    fun tearDown() {
        temp.deleteRecursively()
    }

    // Um novo ModManager na mesma pasta equivale a reabrir o app
    private fun newManager(limits: ModLimits = ModLimits(), timeoutMs: Long = 2000, decode: (File) -> Any = { "imagem" }) =
        ModManager(File(temp, "mods"), decode, limits, timeoutMs)

    private fun manifest(id: String) =
        """{"id":"$id","name":"Teste","version":"1.0","author":"Eu","description":"Um mod"}"""

    private fun zip(vararg files: Pair<String, String>): ByteArrayInputStream {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { out ->
            files.forEach { (name, content) ->
                out.putNextEntry(ZipEntry(name))
                out.write(content.toByteArray())
                out.closeEntry()
            }
        }
        return ByteArrayInputStream(bytes.toByteArray())
    }

    private fun mod(id: String, theme: String = """{"accentColor":"#00FF00"}""") =
        zip("manifest.json" to manifest(id), "themes/theme.json" to theme)

    private fun refused(input: ByteArrayInputStream, target: ModManager = manager) {
        try {
            target.install(input)
            fail("deveria ter recusado")
        } catch (_: ModException) {
        }
        assertTrue(target.list().isEmpty())
        assertTrue(target.storage.staging.list().orEmpty().isEmpty())
    }

    @Test
    fun importaZipValidoEPreservaAoReabrir() {
        manager.install(mod("com.teste.um"))
        val installed = newManager().list().single()
        assertEquals("Teste", installed.manifest?.name)
        assertEquals("Eu", installed.manifest?.author)
        assertFalse(installed.enabled)
    }

    @Test
    fun recusaZipInvalidoEManifestoRuim() {
        refused(ByteArrayInputStream("não sou zip".toByteArray()))
        refused(zip("themes/theme.json" to "{}"))
        refused(zip("manifest.json" to "{quebrado"))
        refused(zip("manifest.json" to """{"id":"com.x.y","name":"Sem o resto"}"""))
        refused(zip("manifest.json" to manifest("../fora")))
    }

    @Test
    fun protegeContraZipSlip() {
        listOf("../fora.txt", "themes/../../fora.txt", "/fora.txt", "themes\\..\\fora.txt").forEach {
            refused(zip("manifest.json" to manifest("com.teste.um"), it to "x"))
        }
        assertFalse(temp.walk().any { it.name == "fora.txt" })
    }

    @Test
    fun recusaCodigoXmlEArquivosGrandes() {
        val base = "manifest.json" to manifest("com.teste.um")
        refused(zip(base, "scripts/a.dex" to "x"))
        refused(zip(base, "assets/a.so" to "x"))
        refused(zip(base, "screens/tela.xml" to "<x/>"))
        refused(zip(base, "assets/a.txt" to "PK\u0003\u0004apk"))
        refused(zip(base, "textures/a.png" to "isto não é png"))
        val small = newManager(ModLimits(maxFileBytes = 200))
        refused(zip(base, "assets/a.txt" to "a".repeat(500)), small)
    }

    @Test
    fun recusaIdRepetidoSemSobrescrever() {
        manager.install(mod("com.teste.um"))
        try {
            manager.install(zip("manifest.json" to manifest("com.teste.um")))
            fail()
        } catch (_: ModException) {
        }
        assertTrue(manager.storage.resolve("com.teste.um", "themes/theme.json").exists())
    }

    @Test
    fun umModNaoAlcancaArquivosDeOutro() {
        manager.install(mod("com.teste.um"))
        manager.install(mod("com.teste.dois", """{"backgroundImage":"../com.teste.um/themes/theme.json"}"""))
        manager.setEnabled("com.teste.dois", true)
        manager.load()
        assertFalse(manager.recovery.isEnabled("com.teste.dois"))
        assertNotNull(manager.recovery.disabledReason("com.teste.dois"))
    }

    @Test
    fun ativaEDesativa() {
        manager.install(mod("com.teste.um"))
        assertNull(manager.load().accent)
        manager.setEnabled("com.teste.um", true)
        assertEquals(0xFF00FF00.toInt(), manager.load().accent)
        assertTrue(newManager().recovery.isEnabled("com.teste.um"))
        manager.setEnabled("com.teste.um", false)
        assertNull(manager.load().accent)
    }

    @Test
    fun desinstalaSomenteOModEscolhido() {
        manager.install(mod("com.teste.um"))
        manager.install(mod("com.teste.dois"))
        val original = File(temp, "musica.mp3").apply { writeText("original") }
        manager.uninstall("com.teste.um")
        assertEquals(listOf("com.teste.dois"), manager.list().map { it.id })
        assertEquals("original", original.readText())
    }

    @Test
    fun modComErroNaoDerrubaOsOutros() {
        manager.install(mod("com.teste.bom"))
        manager.install(mod("com.teste.ruim", "{quebrado"))
        manager.setEnabled("com.teste.bom", true)
        manager.setEnabled("com.teste.ruim", true)
        assertEquals(0xFF00FF00.toInt(), manager.load().accent)
        assertEquals(listOf("com.teste.bom"), manager.recovery.enabledIds())
        assertFalse(manager.recovery.safeMode)
    }

    @Test
    fun modLentoEDesativado() {
        val slow = newManager(timeoutMs = 100) { Thread.sleep(3000); "imagem" }
        slow.install(zip(
            "manifest.json" to manifest("com.teste.lento"),
            "themes/theme.json" to """{"backgroundImage":"textures/a.json"}""",
            "textures/a.json" to "{}"
        ))
        slow.setEnabled("com.teste.lento", true)
        slow.load()
        assertFalse(slow.recovery.isEnabled("com.teste.lento"))
    }

    @Test
    fun quedaDuranteCargaDesativaOMod() {
        manager.setEnabled("com.teste.um", true)
        manager.recovery.beginBoot(1)
        manager.recovery.beginLoad("com.teste.um")

        val reopened = newManager()
        reopened.recovery.onProcessStart(LastExit.CRASH)
        assertFalse(reopened.recovery.isEnabled("com.teste.um"))
        assertFalse(reopened.recovery.safeMode)
        assertTrue(reopened.recovery.takeNotices().isNotEmpty())
    }

    @Test
    fun fechamentoPeloUsuarioNaoContaComoFalha() {
        manager.setEnabled("com.teste.um", true)
        repeat(3) {
            manager.recovery.beginBoot(1)
            manager.recovery.beginLoad("com.teste.um")
            manager.recovery.onProcessStart(LastExit.BENIGN)
        }
        assertTrue(manager.recovery.isEnabled("com.teste.um"))
        assertFalse(manager.recovery.safeMode)
    }

    @Test
    fun interrupcaoSemProvaPrecisaRepetir() {
        manager.setEnabled("com.teste.um", true)
        manager.recovery.beginLoad("com.teste.um")
        manager.recovery.onProcessStart(LastExit.UNKNOWN)
        assertTrue(manager.recovery.isEnabled("com.teste.um"))
        manager.recovery.beginLoad("com.teste.um")
        manager.recovery.onProcessStart(LastExit.UNKNOWN)
        assertFalse(manager.recovery.isEnabled("com.teste.um"))
    }

    @Test
    fun duasQuedasSeguidasEntramEmModoSeguro() {
        manager.install(mod("com.teste.um"))
        manager.setEnabled("com.teste.um", true)
        var app = manager
        repeat(2) {
            app.recovery.beginBoot(1)
            app.load()
            app.recovery.recordCrash()
            app = newManager()
            app.recovery.onProcessStart(LastExit.UNKNOWN)
        }
        assertTrue(app.recovery.safeMode)
        assertNull(app.load().accent)
        assertTrue(app.recovery.isEnabled("com.teste.um")) // nada é apagado nem desativado
        assertTrue(newManager().recovery.safeMode)
        app.recovery.exitSafeMode()
        assertNotNull(app.load().accent)
    }

    @Test
    fun inicializacaoSaudavelZeraAContagem() {
        manager.setEnabled("com.teste.um", true)
        fun crash() {
            manager.recovery.beginBoot(1)
            manager.recovery.onProcessStart(LastExit.CRASH)
        }
        crash()
        manager.recovery.beginBoot(2)
        manager.recovery.confirmHealthy()
        crash()
        assertFalse(manager.recovery.safeMode)
    }

    @Test
    fun recusaCoresQueEscondemOTexto() {
        manager.install(mod("com.teste.destaque", """{"accentColor":"#FFFFFF"}"""))
        manager.install(mod("com.teste.fundo", """{"backgroundColor":"#EEEEEE"}"""))
        manager.setEnabled("com.teste.destaque", true)
        manager.setEnabled("com.teste.fundo", true)
        assertEquals(ModTheme(), manager.load())
        assertTrue(manager.recovery.enabledIds().isEmpty())
    }

    @Test
    fun semModsNadaMuda() {
        manager.recovery.onProcessStart(LastExit.CRASH)
        assertEquals(ModTheme(), manager.load())
        assertFalse(manager.recovery.safeMode)
        assertTrue(manager.list().isEmpty())
    }

    @Test
    fun carregaLayoutDeclarativoEMesclaPorPrioridade() {
        manager.install(zip(
            "manifest.json" to manifest("com.teste.base"),
            "layout.json" to """{"animDurationMs":300,"cornerRadiusDp":16,"listDensity":"compact","progressStyle":"segmented","swipeToQueue":true}"""
        ))
        manager.install(zip(
            "manifest.json" to manifest("com.teste.topo"),
            "layout.json" to """{"progressStyle":"minimal","swipeToQueue":false}"""
        ))
        manager.setEnabled("com.teste.base", true)
        manager.setEnabled("com.teste.topo", true)

        val layout = manager.load().layout
        assertEquals(300L, layout.animDurationMs)
        assertEquals(16f, layout.cornerRadiusDp)
        assertEquals("compact", layout.listDensity)
        assertEquals("minimal", layout.progressStyle)
        assertEquals(false, layout.swipeToQueue)
    }

    @Test
    fun recusaLayoutInvalidoEDesativaMod() {
        manager.install(zip(
            "manifest.json" to manifest("com.teste.layout.ruim"),
            "layout.json" to """{"animDurationMs":99999}"""
        ))
        manager.setEnabled("com.teste.layout.ruim", true)

        val loaded = manager.load()
        assertEquals(ModLayoutSpec(), loaded.layout)
        assertFalse(manager.recovery.isEnabled("com.teste.layout.ruim"))
        assertNotNull(manager.recovery.disabledReason("com.teste.layout.ruim"))
    }
}
