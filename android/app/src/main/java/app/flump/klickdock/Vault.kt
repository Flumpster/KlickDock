package app.flump.klickdock

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The password vault's native side. The vault itself (encryption, items, import and export) lives in the library page.
 * This object only holds what the browser needs while the vault is open: the logins, in memory, and nothing else.
 * It also keeps the Keystore key behind "unlock with fingerprint, face or PIN".
 */
object Vault {
    class Login(val id: String, val name: String, val user: String, val pass: String, val hosts: List<String>, val totp: String = "")

    @Volatile var logins: List<Login> = emptyList()
    @Volatile var open = false

    /** Answers to "unlock the vault" asks that went to the page, by id. */
    private val waiters = HashMap<String, (Boolean) -> Unit>()

    fun set(json: String) {
        try {
            val a = JSONArray(json)
            val out = ArrayList<Login>()
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val hs = ArrayList<String>()
                val h = o.optJSONArray("h")
                if (h != null) for (k in 0 until h.length()) hs.add(h.getString(k))
                out.add(Login(o.optString("id"), o.optString("n"), o.optString("u"), o.optString("p"), hs, o.optString("t")))
            }
            logins = out
            open = true
        } catch (e: Exception) { }
    }

    fun clear() { logins = emptyList(); open = false }

    private fun bare(host: String) = host.lowercase().removePrefix("www.")
    private fun near(h: String, l: Login, mode: String): Int = l.hosts.minOfOrNull { SiteNames.near(h, it, mode) } ?: SiteNames.FAR

    /** The logins of this host's site, the ones saved for this very address first. evil-example.com never gets those of example.com. */
    fun match(host: String, mode: String = "base"): List<Login> {
        val h = bare(host)
        if (h.isEmpty() || mode == "never") return emptyList()
        return logins.map { it to near(h, it, mode) }.filter { it.second < SiteNames.FAR }.sortedBy { it.second }.map { it.first }
    }

    /** The address a login was saved for when it isn't the page's own, to show where it comes from. */
    fun from(host: String, l: Login): String? {
        val h = bare(host)
        if (near(h, l, "base") < 2) return null
        return l.hosts.minByOrNull { SiteNames.near(h, it, "base") }
    }

    /** Where a password typed on a page belongs: login null for a new one, same when it is already saved like this, far when it was saved on another address. */
    class Place(val login: Login?, val same: Boolean, val far: Boolean)

    /** The same choice as vPlace in 06-vault.js, so the button can say what will happen. */
    fun place(host: String, user: String, pass: String, old: String, mode: String): Place {
        val h = bare(host)
        val all = logins.map { it to near(h, it, mode) }.filter { it.second < SiteNames.FAR }
            .filter { (l, _) -> if (user.isEmpty() && old.isNotEmpty()) l.pass == old else l.user.equals(user, true) }
        val best = all.minOfOrNull { it.second } ?: return Place(null, false, false)
        var l = all.filter { it.second == best }.map { it.first }
        l.firstOrNull { it.pass == pass }?.let { return Place(it, true, best == 2) }
        if (old.isNotEmpty()) l.filter { it.pass == old }.let { if (it.isNotEmpty()) l = it }
        return if (l.size > 1 && (best == 2 || user.isEmpty())) Place(null, false, false) else Place(l[0], false, best == 2)
    }

    fun wait(id: String, cb: (Boolean) -> Unit) { synchronized(waiters) { waiters[id] = cb } }
    fun result(id: String, ok: Boolean) { val cb = synchronized(waiters) { waiters.remove(id) }; cb?.invoke(ok) }

    // ---- the safety copy, written by the page (ciphertext only) ----
    private fun file(ctx: Context) = File(File(ctx.filesDir, "library").also { it.mkdirs() }, "vault.json")

    fun mirror(ctx: Context, json: String) {
        try {
            val f = file(ctx)
            if (json.isEmpty()) { f.delete(); return }
            val tmp = File(f.parentFile, "vault.tmp")
            tmp.outputStream().use { it.write(json.toByteArray(Charsets.UTF_8)); it.fd.sync() }
            if (!tmp.renameTo(f)) tmp.delete()
        } catch (e: Exception) { }
    }

    fun load(ctx: Context): String = try { file(ctx).takeIf { it.exists() }?.readText(Charsets.UTF_8) ?: "" } catch (e: Exception) { "" }

    fun exists(ctx: Context): Boolean = file(ctx).exists()
    fun quickOn(ctx: Context): Boolean = try { org.json.JSONObject(load(ctx)).optString("quick", "").isNotEmpty() } catch (e: Exception) { false }

    // ---- unlock with the phone's own lock ----
    private const val ALIAS = "kd_vault_quick"

    private fun key(create: Boolean): SecretKey? {
        val ks = KeyStore.getInstance("AndroidKeyStore"); ks.load(null)
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        if (!create) return null
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val b = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
        @Suppress("DEPRECATION")
        b.setUserAuthenticationValidityDurationSeconds(20)
        g.init(b.build())
        return g.generateKey()
    }

    /** Locks the vault key with the Keystore key. The phone's lock must have been confirmed a moment ago. Returns text to keep, or null. */
    fun wrap(raw: ByteArray): String? {
        val k = key(true) ?: return null
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, k)
        val ct = c.doFinal(raw)
        return Base64.encodeToString(c.iv, Base64.NO_WRAP) + "." + Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    fun unwrap(blob: String): ByteArray? {
        val k = key(false) ?: return null
        val p = blob.split(".")
        if (p.size != 2) return null
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, Base64.decode(p[0], Base64.NO_WRAP)))
        return c.doFinal(Base64.decode(p[1], Base64.NO_WRAP))
    }

    fun dropKey() { try { val ks = KeyStore.getInstance("AndroidKeyStore"); ks.load(null); ks.deleteEntry(ALIAS) } catch (e: Exception) { } }

    // ---- a strong password for sign-up forms ----
    fun generate(len: Int = 20): String {
        val sets = listOf("ABCDEFGHJKLMNPQRSTUVWXYZ", "abcdefghijkmnopqrstuvwxyz", "23456789", "!@#$%^&*-_=+?")
        val all = sets.joinToString("")
        val r = SecureRandom()
        val out = ArrayList<Char>()
        sets.forEach { out.add(it[r.nextInt(it.length)]) }
        while (out.size < len) out.add(all[r.nextInt(all.length)])
        out.shuffle(r)
        return out.joinToString("")
    }
}
