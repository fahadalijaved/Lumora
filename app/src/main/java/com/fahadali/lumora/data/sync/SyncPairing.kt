package com.fahadali.lumora.data.sync

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The other side isn't who it should be, or the number was wrong. */
class NotPaired(message: String) : IOException(message)

/**
 * How a phone and a TV come to one key, and talk with it. Both make a key pair for the occasion (ECDH, P-256: every Android
 * has it) and then show each other that they know the same secret:
 *
 * - the QR code's ([bySecret]): 128 random bits, nothing to guess;
 * - the 6-digit number's ([byNumber]): guessable, so it is never sent, nor anything it could be tried against. It is shown bit
 *   by bit, each side bound to its answer before it sees the other's (as Bluetooth does with a passkey): somebody in between
 *   is found out at the first wrong bit and learns no more than that. A number is good for ONE try: the caller makes a new one;
 * - later the key of the pairing itself ([byKey]), with a new session key every time.
 *
 * [phone]: which side this is. The two never answer with the same bytes, so nothing can be sent back to where it came from.
 */
class SyncPairing(input: InputStream, output: OutputStream, private val phone: Boolean) {
    private val din = DataInputStream(input)
    private val out = DataOutputStream(output)
    private val random = SecureRandom()

    /** Both public keys: every proof is about these two, so a proof is of no use in another conversation. */
    private lateinit var both: ByteArray
    private lateinit var shared: ByteArray

    fun bySecret(secret: ByteArray): ByteArray {
        require(secret.size >= 16)
        meet()
        prove(secret, "qr")
        return derive(shared, "pair")
    }

    fun byNumber(number: String): ByteArray {
        require(number.length == DIGITS && number.all(Char::isDigit))
        meet()
        val n = number.toInt()
        for (i in 0 until BITS) {
            val bit = (n shr i) and 1
            val mine = ByteArray(16).also(random::nextBytes)
            val bound = bind(mine, i, bit, phone)
            if (phone) {
                send(bound)
                val theirs = take(32)
                send(mine)
                check(theirs, bind(take(16), i, bit, false))
            } else {
                val theirs = take(32)
                send(bound)
                check(theirs, bind(take(16), i, bit, true))
                send(mine)
            }
        }
        return derive(shared, "pair")
    }

    /** A new conversation of two that are paired: [key] is what the pairing gave. */
    fun byKey(key: ByteArray): SyncChannel {
        meet()
        prove(key, "again")
        val s = hmac(key, shared)
        return SyncChannel(din, out, send = derive(s, if (phone) "to tv" else "to phone"), take = derive(s, if (phone) "to phone" else "to tv"))
    }

    private fun meet() {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec(CURVE), random) }.generateKeyPair()
        val spec = (pair.public as ECPublicKey).params
        val mine = pack((pair.public as ECPublicKey).w)
        send(mine)
        val theirs = take(POINT)
        if (theirs.contentEquals(mine)) throw NotPaired("own key came back")
        both = if (phone) mine + theirs else theirs + mine
        shared = KeyAgreement.getInstance("ECDH").run {
            init(pair.private)
            doPhase(KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(unpack(theirs, spec), spec)), true)
            generateSecret()
        }
    }

    private fun prove(secret: ByteArray, what: String) {
        val mine = hmac(secret, both + shared + "$what ${side(phone)}".toByteArray())
        val expected = hmac(secret, both + shared + "$what ${side(!phone)}".toByteArray())
        // The phone first: a TV says nothing to a stranger.
        if (phone) {
            send(mine)
            check(take(32), expected)
        } else {
            check(take(32), expected)
            send(mine)
        }
    }

    private fun bind(nonce: ByteArray, round: Int, bit: Int, ofPhone: Boolean) =
        hmac(nonce, both + "number $round $bit ${side(ofPhone)}".toByteArray())

    private fun side(phone: Boolean) = if (phone) "phone" else "tv"

    private fun check(got: ByteArray, expected: ByteArray) {
        if (!MessageDigest.isEqual(got, expected)) throw NotPaired("proof")
    }

    private fun derive(secret: ByteArray, what: String): ByteArray = hmac(hmac(both, secret), "lumora $what\u0001".toByteArray())

    private fun send(bytes: ByteArray) {
        out.write(bytes)
        out.flush()
    }

    private fun take(size: Int) = ByteArray(size).also(din::readFully)

    companion object {
        const val DIGITS = 6
        /** 999,999 needs twenty. */
        private const val BITS = 20
        private const val CURVE = "secp256r1"
        private const val HALF = 32
        private const val POINT = HALF * 2

        private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
            Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }

        private fun pack(p: ECPoint): ByteArray = half(p.affineX) + half(p.affineY)

        private fun half(n: BigInteger): ByteArray {
            val b = n.toByteArray().dropWhile { it == 0.toByte() }.toByteArray()
            return ByteArray(HALF - b.size) + b
        }

        /** Only a point of the curve: another one could give our key away. */
        private fun unpack(b: ByteArray, spec: ECParameterSpec): ECPoint {
            val x = BigInteger(1, b.copyOfRange(0, HALF))
            val y = BigInteger(1, b.copyOfRange(HALF, POINT))
            val p = (spec.curve.field as java.security.spec.ECFieldFp).p
            val on = x < p && y < p && (y * y - (x * x * x + spec.curve.a * x + spec.curve.b)).mod(p) == BigInteger.ZERO
            if (!on) throw NotPaired("not a key")
            return ECPoint(x, y)
        }
    }
}

/** What two paired devices say to each other: every piece encrypted (AES-256-GCM), in order, none twice and none left out. */
class SyncChannel internal constructor(private val din: DataInputStream, private val out: DataOutputStream, send: ByteArray, take: ByteArray) {
    private val sendKey = SecretKeySpec(send, "AES")
    private val takeKey = SecretKeySpec(take, "AES")
    private var sent = 0L
    private var taken = 0L

    fun send(bytes: ByteArray) {
        if (bytes.size > MOST) throw IOException("too much at once: ${bytes.size}")
        val sealed = cipher(Cipher.ENCRYPT_MODE, sendKey, sent++).doFinal(bytes)
        out.writeInt(sealed.size)
        out.write(sealed)
        out.flush()
    }

    fun take(): ByteArray {
        val size = din.readInt()
        if (size < TAG || size > MOST + TAG) throw IOException("size $size")
        val sealed = ByteArray(size).also(din::readFully)
        return try {
            cipher(Cipher.DECRYPT_MODE, takeKey, taken++).doFinal(sealed)
        } catch (e: java.security.GeneralSecurityException) {
            throw NotPaired("sealed by somebody else")
        }
    }

    private fun cipher(mode: Int, key: SecretKeySpec, count: Long): Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, key, GCMParameterSpec(TAG * 8, java.nio.ByteBuffer.allocate(12).putInt(0).putLong(count).array()))
    }

    private companion object {
        const val TAG = 16
        /** A profile's picture and a very long list of hidden channels fit; a stranger can't fill the memory. */
        const val MOST = 24 * 1024 * 1024
    }
}
