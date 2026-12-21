package com.docuflow.pdf.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDSignatureField
import com.tom_roush.pdfbox.util.Matrix
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.PDSignature
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.SignatureInterface
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.SignatureOptions
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x500.X500NameBuilder
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.asn1.x500.style.IETFUtils
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.ExtendedKeyUsage
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.KeyPurposeId
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.cert.X509CertificateHolder
import org.bouncycastle.cert.jcajce.JcaCertStore
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.cms.CMSProcessableByteArray
import org.bouncycastle.cms.CMSSignedData
import org.bouncycastle.cms.CMSSignedDataGenerator
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder
import org.bouncycastle.util.Selector
import java.io.File
import java.io.FileOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Calendar
import java.util.Date

/** A signing certificate stored in the app (a PKCS#12 file protected by the user's PIN or password). */
data class SigningCert(val file: File, val name: String, val email: String?, val issuer: String, val selfSigned: Boolean, val notAfter: Date)

/** Result of checking one signature in a PDF. */
data class SignatureCheck(
    val signer: String, val date: Date?, val reason: String?, val location: String?,
    val intact: Boolean, val coversWholeFile: Boolean, val selfSigned: Boolean, val issuer: String, val expired: Boolean, val error: String? = null
)

class WrongPinException : Exception("Wrong PIN or password")

/**
 * Cryptographic PDF signatures (PAdES-style detached CMS, the same kind Adobe Acrobat creates and verifies).
 * Certificates are either created on the device (self-signed) or imported from a .p12/.pfx file.
 */
object DigitalSign {
    // A fresh provider instance avoids clashing with Android's built-in, trimmed "BC" provider.
    private val bc = BouncyCastleProvider()

    private fun dir(ctx: Context) = File(ctx.filesDir, "certs").apply { mkdirs() }

    private fun cn(name: X500Name, style: org.bouncycastle.asn1.ASN1ObjectIdentifier = BCStyle.CN): String? =
        name.getRDNs(style).firstOrNull()?.first?.value?.let { IETFUtils.valueToString(it) }

    private fun open(file: File, pin: CharArray): Triple<PrivateKey, Array<X509Certificate>, KeyStore> {
        val ks = KeyStore.getInstance("PKCS12", bc)
        try { file.inputStream().use { ks.load(it, pin) } } catch (e: java.io.IOException) { throw WrongPinException() }
        val alias = ks.aliases().toList().firstOrNull { ks.isKeyEntry(it) } ?: error("No private key in this certificate file")
        val key = ks.getKey(alias, pin) as? PrivateKey ?: throw WrongPinException()
        val chain = ks.getCertificateChain(alias)?.map { it as X509Certificate }?.toTypedArray()
            ?: arrayOf(ks.getCertificate(alias) as X509Certificate)
        return Triple(key, chain, ks)
    }

    private fun describe(file: File, cert: X509Certificate): SigningCert {
        val holder = X509CertificateHolder(cert.encoded)
        return SigningCert(file, cn(holder.subject) ?: holder.subject.toString(), cn(holder.subject, BCStyle.EmailAddress),
            cn(holder.issuer) ?: holder.issuer.toString(), holder.subject == holder.issuer, cert.notAfter)
    }

    /** Lists stored certificates. Metadata is kept beside each file so listing needs no PIN. */
    fun list(ctx: Context): List<SigningCert> = dir(ctx).listFiles { f -> f.extension == "p12" }?.mapNotNull { f ->
        val meta = File(f.path + ".cer")
        runCatching {
            val cert = java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(meta.inputStream().use { it.readBytes() }.inputStream()) as X509Certificate
            describe(f, cert)
        }.getOrNull()
    }?.sortedBy { it.name.lowercase() } ?: emptyList()

    private fun store(ctx: Context, p12: ByteArray, cert: X509Certificate): SigningCert {
        val f = File(dir(ctx), "cert_${System.currentTimeMillis()}.p12")
        f.writeBytes(p12)
        File(f.path + ".cer").writeBytes(cert.encoded)
        return describe(f, cert)
    }

    fun delete(cert: SigningCert) { cert.file.delete(); File(cert.file.path + ".cer").delete() }

    /** Creates a self-signed signing certificate valid for [years] years. */
    fun create(ctx: Context, name: String, email: String?, organization: String?, pin: CharArray, years: Int = 5): SigningCert {
        val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048, SecureRandom()) }
        val kp = kpg.generateKeyPair()
        val subject = X500NameBuilder(BCStyle.INSTANCE).apply {
            addRDN(BCStyle.CN, name.trim())
            organization?.trim()?.takeIf { it.isNotEmpty() }?.let { addRDN(BCStyle.O, it) }
            email?.trim()?.takeIf { it.isNotEmpty() }?.let { addRDN(BCStyle.EmailAddress, it) }
        }.build()
        val now = Date()
        val until = Calendar.getInstance().apply { add(Calendar.YEAR, years) }.time
        val builder = JcaX509v3CertificateBuilder(subject, BigInteger(64, SecureRandom()).abs(), now, until, subject, kp.public)
            .addExtension(Extension.basicConstraints, true, BasicConstraints(false))
            .addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.digitalSignature or KeyUsage.nonRepudiation))
            .addExtension(Extension.extendedKeyUsage, false, ExtendedKeyUsage(arrayOf(KeyPurposeId.id_kp_emailProtection, KeyPurposeId.id_kp_codeSigning)))
        val signer = JcaContentSignerBuilder("SHA256withRSA").setProvider(bc).build(kp.private)
        val cert = JcaX509CertificateConverter().setProvider(bc).getCertificate(builder.build(signer))
        val ks = KeyStore.getInstance("PKCS12", bc).apply { load(null, null); setKeyEntry("sign", kp.private, pin, arrayOf(cert)) }
        val out = java.io.ByteArrayOutputStream(); ks.store(out, pin)
        return store(ctx, out.toByteArray(), cert)
    }

    /** Imports a .p12/.pfx file after checking that the password opens it. */
    fun import(ctx: Context, src: File, password: CharArray): SigningCert {
        val (_, chain, _) = open(src, password)
        return store(ctx, src.readBytes(), chain[0])
    }

    /** Signs [src] into [out]. The signature covers the whole file; any later change invalidates it. */
    /** A visible signature box: [rect] is relative (0..1) to the page as displayed, [image] is drawn upright inside it. */
    class VisibleBox(val page: Int, val rect: RectF, val image: Bitmap)

    /**
     * A one-page template whose signature widget shows [box]. PDFBox copies the widget into the signed file,
     * so the box is part of the signature itself and the page content (and any earlier signature) stays untouched.
     */
    private fun visualTemplate(doc: PDDocument, box: VisibleBox): InputStream {
        val src = doc.getPage(box.page)
        val crop = src.cropBox
        val x = crop.lowerLeftX; val y = crop.lowerLeftY; val w = crop.width; val h = crop.height
        val rot = (src.rotation % 360 + 360) % 360
        // Maps a point of the displayed page (u right, v up, both 0..1) to user space, like PdfOps.stampOverlays.
        val m = when (rot) {
            90 -> Matrix(0f, h, -w, 0f, x + w, y)
            180 -> Matrix(-w, 0f, 0f, -h, x + w, y + h)
            270 -> Matrix(0f, -h, w, 0f, x, y + h)
            else -> Matrix(w, 0f, 0f, h, x, y)
        }
        val p1 = m.transformPoint(box.rect.left, 1 - box.rect.top)
        val p2 = m.transformPoint(box.rect.right, 1 - box.rect.bottom)
        val rect = PDRectangle(minOf(p1.x, p2.x), minOf(p1.y, p2.y), Math.abs(p2.x - p1.x), Math.abs(p2.y - p1.y))
        PDDocument().use { t ->
            val page = PDPage(src.mediaBox); t.addPage(page)
            val acro = PDAcroForm(t); t.documentCatalog.acroForm = acro
            val field = PDSignatureField(acro)
            val widget = field.widgets[0]
            acro.isSignaturesExist = true; acro.isAppendOnly = true
            acro.cosObject.isDirect = true
            acro.fields.add(field)
            widget.rectangle = rect
            val form = PDFormXObject(PDStream(t))
            form.resources = PDResources(); form.formType = 1
            form.bBox = PDRectangle(rect.width, rect.height)
            val ap = PDAppearanceDictionary(); ap.cosObject.isDirect = true
            val aps = PDAppearanceStream(form.cosObject)
            ap.setNormalAppearance(aps); widget.appearance = ap
            val rw = rect.width; val rh = rect.height
            // Draw the image upright as the page is displayed (annotations turn with the page).
            val im = when (rot) {
                90 -> Matrix(0f, rh, -rw, 0f, rw, 0f)
                180 -> Matrix(-rw, 0f, 0f, -rh, rw, rh)
                270 -> Matrix(0f, -rh, rw, 0f, 0f, rh)
                else -> Matrix(rw, 0f, 0f, rh, 0f, 0f)
            }
            PDPageContentStream(t, aps).use { cs -> cs.drawImage(LosslessFactory.createFromImage(t, box.image), im) }
            val bytes = ByteArrayOutputStream().also { t.save(it) }.toByteArray()
            return ByteArrayInputStream(bytes)
        }
    }

    fun sign(src: File, out: File, cert: SigningCert, pin: CharArray, reason: String?, location: String?, visible: VisibleBox? = null) {
        val (key, chain, _) = open(cert.file, pin)
        val holder = X509CertificateHolder(chain[0].encoded)
        val algorithm = if (key.algorithm.equals("EC", true) || key.algorithm.equals("ECDSA", true)) "SHA256withECDSA" else "SHA256withRSA"
        val signatureInterface = SignatureInterface { content ->
            val gen = CMSSignedDataGenerator()
            val contentSigner = JcaContentSignerBuilder(algorithm).setProvider(bc).build(key)
            gen.addSignerInfoGenerator(JcaSignerInfoGeneratorBuilder(JcaDigestCalculatorProviderBuilder().setProvider(bc).build()).build(contentSigner, holder))
            gen.addCertificates(JcaCertStore(chain.toList()))
            gen.generate(CMSProcessableByteArray(content.readBytes()), false).encoded
        }
        PDDocument.load(src).use { doc ->
            if (doc.isEncrypted) error("Remove the PDF password before signing")
            val sig = PDSignature().apply {
                setFilter(PDSignature.FILTER_ADOBE_PPKLITE)
                setSubFilter(PDSignature.SUBFILTER_ADBE_PKCS7_DETACHED)
                name = cert.name
                reason?.takeIf { it.isNotBlank() }?.let { this.reason = it }
                location?.takeIf { it.isNotBlank() }?.let { this.location = it }
                signDate = Calendar.getInstance()
            }
            SignatureOptions().use { opts ->
                opts.preferredSignatureSize = SignatureOptions.DEFAULT_SIGNATURE_SIZE * 2
                visible?.let { opts.setVisualSignature(visualTemplate(doc, it)); opts.page = it.page }
                doc.addSignature(sig, signatureInterface, opts)
                FileOutputStream(out).use { doc.saveIncremental(it) }
            }
        }
    }

    /** Checks every signature in [file]: whether the signed bytes are unchanged and who signed them. */
    fun verify(file: File, password: String? = null): List<SignatureCheck> {
        val bytes = file.readBytes()
        return (if (password.isNullOrEmpty()) PDDocument.load(bytes) else PDDocument.load(bytes, password)).use { doc ->
            doc.signatureDictionaries.map { sig ->
                try {
                    val contents = sig.getContents(bytes)
                    val signed = sig.getSignedContent(bytes)
                    val cms = CMSSignedData(CMSProcessableByteArray(signed), contents)
                    val info = cms.signerInfos.signers.first()
                    @Suppress("UNCHECKED_CAST")
                    val certHolder = cms.certificates.getMatches(info.sid as Selector<X509CertificateHolder>).first()
                    val intact = info.verify(JcaSimpleSignerInfoVerifierBuilder().setProvider(bc).build(certHolder))
                    val br = sig.byteRange
                    val covers = br.size == 4 && br[0] == 0 && br[2] + br[3] == bytes.size
                    val when_ = sig.signDate?.time
                    SignatureCheck(cn(certHolder.subject) ?: sig.name ?: "?", when_, sig.reason, sig.location, intact, covers,
                        certHolder.subject == certHolder.issuer, cn(certHolder.issuer) ?: certHolder.issuer.toString(),
                        certHolder.notAfter.before(when_ ?: Date()))
                } catch (e: Exception) {
                    SignatureCheck(sig.name ?: "?", sig.signDate?.time, sig.reason, sig.location, false, false, false, "?", false,
                        e.message ?: e.javaClass.simpleName)
                }
            }
        }
    }
}
