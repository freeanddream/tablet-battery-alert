package com.prefree.batteryalert.alert

import com.prefree.batteryalert.data.AlertConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlin.concurrent.thread

class BatteryAlertEngineTest {

    @Test
    fun triggersAt15PercentFollowsUpAt10And5AndResetsAfterCharging() {
        // 16% -> 알림 없음
        assertEquals(
            BatteryTriggerPolicy.Decision.None,
            BatteryTriggerPolicy.evaluate(16, isCharging = false, thresholdPercent = 15, extraReminders = true, lastNotifiedMilestone = null)
        )

        // 15% 도달 -> 첫 알림 트리거
        val first = BatteryTriggerPolicy.evaluate(15, isCharging = false, thresholdPercent = 15, extraReminders = true, lastNotifiedMilestone = null)
        assertEquals(BatteryTriggerPolicy.Decision.Trigger(milestonePercent = 15, isFollowUp = false), first)

        // 14%, 11% -> 중복 발송 없음
        assertEquals(
            BatteryTriggerPolicy.Decision.None,
            BatteryTriggerPolicy.evaluate(14, isCharging = false, thresholdPercent = 15, extraReminders = true, lastNotifiedMilestone = 15)
        )

        // 10% 도달 -> 재알림 트리거
        val second = BatteryTriggerPolicy.evaluate(10, isCharging = false, thresholdPercent = 15, extraReminders = true, lastNotifiedMilestone = 15)
        assertEquals(BatteryTriggerPolicy.Decision.Trigger(milestonePercent = 10, isFollowUp = true), second)

        // 5% 도달 -> 마지막 재알림 트리거
        val third = BatteryTriggerPolicy.evaluate(5, isCharging = false, thresholdPercent = 15, extraReminders = true, lastNotifiedMilestone = 10)
        assertEquals(BatteryTriggerPolicy.Decision.Trigger(milestonePercent = 5, isFollowUp = true), third)

        // 충전기 연결 후 18%(+5% 미만) -> 아직 리셋 안 함
        assertEquals(
            BatteryTriggerPolicy.Decision.None,
            BatteryTriggerPolicy.evaluate(18, isCharging = true, thresholdPercent = 15, extraReminders = true, lastNotifiedMilestone = 5)
        )

        // 충전 20% 이상 회복 -> 다음 사이클을 위해 리셋
        assertEquals(
            BatteryTriggerPolicy.Decision.Reset,
            BatteryTriggerPolicy.evaluate(20, isCharging = true, thresholdPercent = 15, extraReminders = true, lastNotifiedMilestone = 5)
        )
    }

    @Test
    fun parsesMultipleRecipientsCleanly() {
        val cfg = AlertConfig(
            emailTo = "a@gmail.com, b@naver.com;\n",
            smsRecipients = "010-1234-5678, 010 9999 0000"
        )
        assertEquals(listOf("a@gmail.com", "b@naver.com"), cfg.parsedEmailRecipients())
        assertEquals(listOf("010-1234-5678", "01099990000"), cfg.parsedSmsRecipients())
    }

    @Test
    fun smtpClientAuthenticatesAndSendsUtf8KoreanMail() = runBlocking {
        val cmds = mutableListOf<String>()
        val bodyBuf = StringBuilder()

        val server = ServerSocket(0)
        val serverThread = thread {
            server.use { srv ->
                srv.accept().use { sock ->
                    val reader = BufferedReader(InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8))
                    val writer = BufferedWriter(OutputStreamWriter(sock.getOutputStream(), StandardCharsets.UTF_8))
                    fun send(line: String) {
                        writer.write("$line\r\n")
                        writer.flush()
                    }
                    send("220 mock.smtp.local ESMTP ready")
                    var inData = false
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (inData) {
                            if (line == ".") {
                                inData = false
                                send("250 OK queued")
                            } else {
                                bodyBuf.append(line).append("\n")
                            }
                            continue
                        }
                        cmds.add(line)
                        when {
                            line.startsWith("EHLO") -> {
                                send("250-mock.smtp.local")
                                send("250 AUTH LOGIN PLAIN")
                            }
                            line == "AUTH LOGIN" -> {
                                send("334 VXNlcm5hbWU6")
                                cmds.add("U:" + (reader.readLine() ?: ""))
                                send("334 UGFzc3dvcmQ6")
                                cmds.add("P:" + (reader.readLine() ?: ""))
                                send("235 Authenticated")
                            }
                            line.startsWith("MAIL FROM:") -> send("250 OK")
                            line.startsWith("RCPT TO:") -> send("250 OK")
                            line == "DATA" -> {
                                inData = true
                                send("354 Go ahead")
                            }
                            line == "QUIT" -> {
                                send("221 Bye")
                                break
                            }
                        }
                    }
                }
            }
        }

        SmtpEmailClient.send(
            SmtpEmailClient.Request(
                host = "127.0.0.1",
                port = server.localPort,
                username = "tab@gmail.com",
                password = "app-password-16",
                toAddresses = listOf("owner@naver.com"),
                subject = "[충전 필요] Galaxy Tab 배터리 15%",
                body = "태블릿 배터리가 15%입니다. 충전해 주세요.",
                securityMode = SmtpEmailClient.SecurityMode.PLAIN_TEST_ONLY
            )
        )

        serverThread.join(5000)

        val expectedUser = Base64.getEncoder().encodeToString("tab@gmail.com".toByteArray())
        val expectedPass = Base64.getEncoder().encodeToString("app-password-16".toByteArray())
        assertTrue(cmds.contains("U:$expectedUser"))
        assertTrue(cmds.contains("P:$expectedPass"))
        assertTrue(cmds.contains("RCPT TO:<owner@naver.com>"))
        assertTrue(bodyBuf.toString().contains("Subject: =?UTF-8?B?"))
        assertTrue(bodyBuf.toString().contains("Content-Type: text/plain; charset=UTF-8"))
    }
}
