package com.prefree.batteryalert.alert

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import javax.net.SocketFactory
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Gmail(465/587), 네이버(465), 다음/카카오(465) 등 표준 SMTP 서버로
 * UTF-8 한글 메일을 직접 전송하는 경량 TLS/STARTTLS SMTP 클라이언트.
 */
object SmtpEmailClient {

    enum class SecurityMode {
        IMPLICIT_TLS,
        STARTTLS,
        PLAIN_TEST_ONLY
    }

    data class Request(
        val host: String,
        val port: Int,
        val username: String,
        val password: String,
        val fromAddress: String = username,
        val toAddresses: List<String>,
        val subject: String,
        val body: String,
        val securityMode: SecurityMode = if (port == 465) SecurityMode.IMPLICIT_TLS else SecurityMode.STARTTLS,
        val timeoutMs: Int = 15_000
    )

    suspend fun send(
        request: Request,
        socketFactory: SocketFactory = SocketFactory.getDefault(),
        resolveHost: (String) -> InetAddress = { InetAddress.getByName(it) }
    ) = withContext(Dispatchers.IO) {
        val host = request.host.trim()
        val user = request.username.trim()
        val from = request.fromAddress.trim().ifBlank { user }
        val recipients = request.toAddresses.map { it.trim() }.filter { it.isNotBlank() }

        require(host.isNotBlank()) { "SMTP 서버 주소를 입력해 주세요." }
        require(request.port in 1..65535) { "올바른 SMTP 포트 번호를 입력해 주세요." }
        require(from.contains("@")) { "보내는 이메일 주소가 올바르지 않습니다." }
        require(recipients.isNotEmpty() && recipients.all { it.contains("@") }) {
            "받는 이메일 주소를 올바르게 입력해 주세요."
        }

        val addr = resolveHost(host)
        val rawSocket = socketFactory.createSocket()
        rawSocket.connect(InetSocketAddress(addr, request.port), request.timeoutMs)
        rawSocket.soTimeout = request.timeoutMs

        var activeSocket: Socket = rawSocket
        try {
            if (request.securityMode == SecurityMode.IMPLICIT_TLS) {
                val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
                val sslSocket = sslFactory.createSocket(rawSocket, host, request.port, true) as SSLSocket
                sslSocket.soTimeout = request.timeoutMs
                sslSocket.startHandshake()
                activeSocket = sslSocket
            }

            var reader = BufferedReader(InputStreamReader(activeSocket.getInputStream(), StandardCharsets.UTF_8))
            var writer = BufferedWriter(OutputStreamWriter(activeSocket.getOutputStream(), StandardCharsets.UTF_8))

            expectCode(readResponse(reader), 220, "SMTP 서버 응답")

            writeLine(writer, "EHLO batteryalert.local")
            expectCode(readResponse(reader), 250, "EHLO")

            if (request.securityMode == SecurityMode.STARTTLS) {
                writeLine(writer, "STARTTLS")
                expectCode(readResponse(reader), 220, "STARTTLS")
                val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
                val sslSocket = sslFactory.createSocket(activeSocket, host, request.port, true) as SSLSocket
                sslSocket.soTimeout = request.timeoutMs
                sslSocket.startHandshake()
                activeSocket = sslSocket
                reader = BufferedReader(InputStreamReader(activeSocket.getInputStream(), StandardCharsets.UTF_8))
                writer = BufferedWriter(OutputStreamWriter(activeSocket.getOutputStream(), StandardCharsets.UTF_8))

                writeLine(writer, "EHLO batteryalert.local")
                expectCode(readResponse(reader), 250, "EHLO(TLS)")
            }

            if (user.isNotBlank() || request.password.isNotBlank()) {
                authenticate(reader, writer, user, request.password)
            }

            writeLine(writer, "MAIL FROM:<$from>")
            expectCode(readResponse(reader), 250, "MAIL FROM")

            for (rcpt in recipients) {
                writeLine(writer, "RCPT TO:<$rcpt>")
                val rcptResp = readResponse(reader)
                val code = parseCode(rcptResp)
                if (code != 250 && code != 251) {
                    throw IOException("수신자($rcpt) 거부됨: ${rcptResp.joinToString(" ")}")
                }
            }

            writeLine(writer, "DATA")
            expectCode(readResponse(reader), 354, "DATA")

            writer.write(buildMimeMessage(from, recipients, request.subject, request.body))
            writer.write("\r\n.\r\n")
            writer.flush()
            expectCode(readResponse(reader), 250, "메일 전송")

            runCatching {
                writeLine(writer, "QUIT")
                readResponse(reader)
            }
        } finally {
            runCatching { activeSocket.close() }
        }
    }

    private fun authenticate(
        reader: BufferedReader,
        writer: BufferedWriter,
        user: String,
        pass: String
    ) {
        writeLine(writer, "AUTH LOGIN")
        val initResp = readResponse(reader)
        if (parseCode(initResp) == 334) {
            writeLine(writer, encodeBase64(user))
            expectCode(readResponse(reader), 334, "SMTP 아이디 인증")
            writeLine(writer, encodeBase64(pass))
            val passResp = readResponse(reader)
            if (parseCode(passResp) != 235) {
                throw IOException("SMTP 로그인 실패(앱 비밀번호를 확인하세요): ${passResp.joinToString(" ")}")
            }
            return
        }

        val plain = "\u0000$user\u0000$pass"
        writeLine(writer, "AUTH PLAIN ${encodeBase64(plain)}")
        val plainResp = readResponse(reader)
        if (parseCode(plainResp) != 235) {
            throw IOException("SMTP 로그인 실패(앱 비밀번호를 확인하세요): ${plainResp.joinToString(" ")}")
        }
    }

    internal fun buildMimeMessage(
        from: String,
        recipients: List<String>,
        subject: String,
        body: String
    ): String {
        val dateStr = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).format(Date())
        val encodedSubject = "=?UTF-8?B?${encodeBase64(subject)}?="
        val encodedBody = encodeBase64Mime(body)
        return buildString {
            append("From: <$from>\r\n")
            append("To: ${recipients.joinToString(", ") { "<$it>" }}\r\n")
            append("Date: $dateStr\r\n")
            append("Subject: $encodedSubject\r\n")
            append("MIME-Version: 1.0\r\n")
            append("Content-Type: text/plain; charset=UTF-8\r\n")
            append("Content-Transfer-Encoding: base64\r\n")
            append("\r\n")
            append(encodedBody)
        }
    }

    private fun writeLine(writer: BufferedWriter, line: String) {
        writer.write(line)
        writer.write("\r\n")
        writer.flush()
    }

    private fun readResponse(reader: BufferedReader): List<String> {
        val lines = mutableListOf<String>()
        while (true) {
            val line = reader.readLine() ?: throw IOException("SMTP 서버 연결이 끊어졌습니다.")
            lines.add(line)
            if (line.length < 4 || line[3] != '-') break
        }
        return lines
    }

    private fun parseCode(lines: List<String>): Int =
        lines.lastOrNull().orEmpty().take(3).toIntOrNull() ?: -1

    private fun expectCode(lines: List<String>, expected: Int, step: String) {
        val code = parseCode(lines)
        if (code != expected) {
            throw IOException("SMTP $step 실패($code): ${lines.joinToString(" ")}")
        }
    }

    private fun encodeBase64(text: String): String =
        Base64.getEncoder().encodeToString(text.toByteArray(StandardCharsets.UTF_8))

    private fun encodeBase64Mime(text: String): String =
        Base64.getMimeEncoder(76, byteArrayOf('\r'.code.toByte(), '\n'.code.toByte()))
            .encodeToString(text.toByteArray(StandardCharsets.UTF_8))
}
