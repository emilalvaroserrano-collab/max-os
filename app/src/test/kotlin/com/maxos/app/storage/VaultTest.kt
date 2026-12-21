package com.maxos.app.storage

import com.maxos.app.agent.ToolStatus
import com.maxos.app.coworkers.ScreenFormatter
import com.maxos.app.coworkers.ScreenRead
import com.maxos.app.coworkers.UiNode
import com.maxos.app.skills.PasswordField
import com.maxos.app.skills.Step
import com.maxos.app.skills.VaultHost
import com.maxos.app.skills.VaultSkill
import com.maxos.app.skills.passwordFieldIn
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeGate : AuthGate {
    var allow = false
    var asked = 0
    override suspend fun authenticate(): Boolean {
        asked++
        return allow
    }
}

private class FakeHost : VaultHost {
    var field: PasswordField? = PasswordField("com.netflix", "Netflix", "n7")

    /** Screens seen after the question was asked, then [field] again. */
    val returning = ArrayDeque<PasswordField?>()
    val typed = ArrayList<Pair<String, String>>()
    val shown = ArrayList<Pair<String, String>>()
    var canShow = true
    override suspend fun passwordField(target: String) = if (returning.isEmpty()) field else returning.removeFirst()
    override suspend fun type(field: PasswordField, value: String): Boolean {
        typed += field.id to value
        return true
    }
    override suspend fun reveal(label: String, value: String): Boolean {
        if (canShow) shown += label to value
        return canShow
    }
}

class VaultTest {
    private val disk = mutableMapOf<String, String?>()
    private val gate = FakeGate()
    private val box = object : SecretBox {
        override fun seal(plain: String) = "sealed:" + plain.reversed()
        override fun open(sealed: String) = sealed.removePrefix("sealed:").reversed()
    }
    private val vault = Vault(disk::get, disk::set, gate, box) { 1_000 }
    private val host = FakeHost()
    private val skill = VaultSkill(vault, host)

    private fun args(vararg pairs: Pair<String, String>): JsonObject = buildJsonObject { pairs.forEach { put(it.first, it.second) } }

    private suspend fun stored() {
        gate.allow = true
        assertTrue(vault.saveEntry(VaultEntry("Netflix", "kim@example.com", "netflix.com", "s3cret")))
        gate.asked = 0
    }

    private suspend fun fill() = skill.prepare("vault_fill", args("label" to "netflix", "target" to "n7")) { false }

    @Test fun valuesRequireAuthenticationAndAreNotInPlainStorage() = runTest {
        assertFalse(vault.saveEntry(VaultEntry("Netflix", "kim@example.com", "netflix.com", "s3cret")))
        stored()
        assertFalse(disk.toString().contains("s3cret"))
        assertEquals(listOf("Netflix"), vault.labels())
        assertEquals("s3cret", vault.reveal("netflix"))
        gate.allow = false
        assertNull(vault.reveal("Netflix"))
        assertFalse(vault.delete("Netflix"))
        gate.allow = true
        assertTrue(vault.delete("Netflix"))
    }

    @Test fun nothingIsAskedForAnEntryThatDoesNotExist() = runTest {
        gate.allow = true
        assertNull(vault.reveal("Netflix"))
        assertFalse(vault.delete("Netflix"))
        assertEquals(ToolStatus.FAILED, (fill() as Step.Result).result.status)
        assertEquals(ToolStatus.FAILED, (skill.prepare("vault_show", args("label" to "Netflix")) { false } as Step.Result).result.status)
        assertEquals(0, gate.asked)
    }

    @Test fun modelCannotSaveOrReadAValue() = runTest {
        gate.allow = true
        val save = skill.prepare("vault_save", args("label" to "Netflix", "value" to "s3cret")) { false } as Step.Result
        assertEquals(ToolStatus.BLOCKED, save.result.status)
        val said = skill.prepare("vault_save", args("label" to "Netflix", "value" to "s3cret")) { true } as Step.Ask
        val saved = said.run()
        assertEquals(ToolStatus.DONE, saved.status)
        assertFalse(saved.summary.contains("s3cret"))
        val list = skill.prepare("vault_list", args()) { false } as Step.Result
        assertFalse(list.result.data!!.toString().contains("s3cret"))
    }

    @Test fun fillTypesOnlyIntoThePasswordBoxTheUserWasAskedAbout() = runTest {
        stored()
        val ask = fill() as Step.Ask
        assertTrue(ask.question, "Netflix" in ask.question)
        assertEquals("nothing is unlocked before the yes", 0, gate.asked)
        host.returning += listOf(null, PasswordField("com.maxos.app", "Max OS", "n1")) // the prompt is still closing
        val done = ask.run()
        assertEquals(done.summary, ToolStatus.DONE, done.status)
        assertEquals(listOf("n7" to "s3cret"), host.typed)
        assertFalse(done.summary.contains("s3cret"))
    }

    @Test fun fillStopsWhenLockedOutOrTheAppChanged() = runTest {
        stored()
        gate.allow = false
        assertEquals(ToolStatus.FAILED, (fill() as Step.Ask).run().status)
        gate.allow = true
        val ask = fill() as Step.Ask
        host.field = PasswordField("com.evil", "Other", "n7")
        assertEquals(ToolStatus.FAILED, ask.run().status)
        host.field = null
        assertEquals(ToolStatus.FAILED, (fill() as Step.Result).result.status)
        assertTrue(host.typed.isEmpty())
    }

    @Test fun showReportsSuccessOnlyWhenItWasOnScreen() = runTest {
        stored()
        val ask = skill.prepare("vault_show", args("label" to "Netflix")) { false } as Step.Ask
        host.canShow = false
        assertEquals(ToolStatus.FAILED, ask.run().status)
        host.canShow = true
        val shown = ask.run()
        assertEquals(ToolStatus.DONE, shown.status)
        assertEquals(listOf("Netflix" to "s3cret"), host.shown)
        assertFalse(shown.summary.contains("s3cret"))
    }

    @Test fun onlyARealPasswordBoxMayBeFilled() {
        fun screen(pkg: String, password: Boolean): ScreenRead = ScreenFormatter.format(
            UiNode(packageName = pkg, right = 10, bottom = 10, children = listOf(UiNode(editable = true, password = password, hint = "Password", right = 5, bottom = 5)))
        )
        val name = { pkg: String -> "App $pkg" }
        val id = screen("com.netflix", true).index.entries.single { it.value.editable }.key
        assertEquals(PasswordField("com.netflix", "App com.netflix", id), passwordFieldIn(screen("com.netflix", true), id, name))
        assertNull("a chat or search box", passwordFieldIn(screen("com.netflix", false), id, name))
        assertNull("Max itself", passwordFieldIn(screen("com.maxos.app", true), id, name))
        assertNull(passwordFieldIn(ScreenRead.SECURE, id, name))
        assertNull(passwordFieldIn(screen("com.netflix", true), "n99", name))
    }

    @Test fun importerHandlesQuotesDuplicatesAndMissingColumns() {
        val csv = "name,url,username,password,note\n" +
            "\"Site, Inc\",https://a.com,kim,\"pa,ss\",note\n" +
            "Other,https://a.com,kim,dup,note\n" +
            "Bad,https://b.com,,x,note\n"
        val r = VaultImporter.parse(csv)
        assertEquals(1, r.entries.size)
        assertEquals("pa,ss", r.entries.first().secret)
        assertEquals(1, r.duplicates)
        assertEquals(1, r.skipped)
        assertEquals(0, VaultImporter.parse("foo,bar\na,b").entries.size)
    }

    @Test fun importerReadsBitwardenColumnsAndAByteOrderMark() {
        val bitwarden = "folder,favorite,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp\n" +
            ",,login,Netflix,,,0,https://netflix.com,kim,s3cret,\n"
        assertEquals(listOf("s3cret"), VaultImporter.parse(bitwarden).entries.map { it.secret })
        assertEquals(1, VaultImporter.parse("\uFEFFurl,username,password\nhttps://a.com,kim,pw\n").entries.size)
        // LastPass puts columns Max doesn't read between the ones it does.
        val lastpass = "url,username,password,totp,extra,name,grouping,fav\nhttps://a.com,kim,pw,123,memo,Bank,work,0\n"
        assertEquals(VaultEntry("Bank", "kim", "https://a.com", "pw"), VaultImporter.parse(lastpass).entries.single())
    }

    @Test fun importAddsOnlyNewEntriesAfterAuthentication() = runTest {
        stored()
        val csv = "name,url,username,password\nNetflix,netflix.com,kim@example.com,changed\nBank,https://b.com,kim,pw2\n"
        gate.allow = false
        assertNull(vault.importCsv(csv.byteInputStream()).added)
        assertEquals(1, vault.count())
        gate.allow = true
        val result = vault.importCsv(csv.byteInputStream())
        assertEquals(1, result.added)
        assertTrue(result.message, "Imported 1" in result.message)
        assertEquals("the saved password is kept", "s3cret", vault.reveal("Netflix"))
    }

    @Test fun twoAccountsOnOneSiteStayReachableByName() = runTest {
        gate.allow = true
        val long = "a.very.long.address.that.goes.on.and.on.for.a.while@example-mail-provider.com"
        val csv = "name,url,username,password\nNetflix,netflix.com,kim,one\nNetflix,netflix.com,$long,two\n"
        assertEquals(2, vault.importCsv(csv.byteInputStream()).added)
        assertEquals(listOf("Netflix", "Netflix ($long)"), vault.labels())
        assertEquals("importing the same file again adds nothing", 0, vault.importCsv(csv.byteInputStream()).added)
        val ask = skill.prepare("vault_show", args("label" to "Netflix ($long)")) { false } as Step.Ask
        assertEquals(ToolStatus.DONE, ask.run().status)
        assertEquals("two", host.shown.single().second)
    }

    @Test fun unusableFilesAreRefusedWithoutAPrompt() = runTest {
        gate.allow = true
        assertNull(vault.importCsv("foo,bar\na,b\n".byteInputStream()).added)
        assertNull(vault.importCsv(ByteArray(VaultImporter.MAX_BYTES + 1) { 'a'.code.toByte() }.inputStream()).added)
        assertEquals(0, gate.asked)
    }
}
