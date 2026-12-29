# 배터리 알림이 (Tablet Battery Alert)

[![Release](https://img.shields.io/badge/release-v1.0.0-66BB6A)](https://github.com/freeanddream/tablet-battery-alert/releases/tag/v1.0.0)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84)](https://github.com/freeanddream/tablet-battery-alert/raw/main/releases/tablet-battery-alert-v1.0.0.apk)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

자주 사용하지 않아 서랍·책상에 두고 방치하는 **Android 태블릿(및 스마트폰)**의 배터리가 **15% 이하**로 떨어지면, 완전 방전 전에 충전할 수 있도록 **이메일(SMTP)** 또는 **문자(SMS)**로 자동 알림을 보내주는 오픈소스 초저전력 앱입니다.

> *Lightweight open-source Android app (Kotlin / Jetpack Compose) that monitors an idle tablet or phone battery and automatically sends an Email (SMTP TLS/STARTTLS) or SMS charge reminder when battery drops to 15% (configurable).*

---

## 주요 기능

* **초저전력 상시 감시**: 평상시 WakeLock을 잡지 않고 Android OS의 `ACTION_BATTERY_CHANGED` 이벤트만 수동 수신하여 대기 배터리 소모를 최소화합니다.
* **장시간 방치·절전(도즈) 모드 대응**:
  * 앱 내 **[배터리 최적화 제외 허용]** 원터치 설정 지원
  * `ACTION_BATTERY_LOW` 보조 수신기 + 재부팅 후 자동 재시작(`BOOT_COMPLETED`)
  * 절전 해제 직후 Wi-Fi 재연결 대기를 위한 3회 자동 재시도(발송 순간에만 일시 WakeLock/WifiLock 사용)
* **15% 이하 자동 발송 + 10%·5% 추가 재알림**:
  * 기본 **15% 이하** 도달 시 1회 자동 발송 (`10% / 15% / 20% / 25% / 30%` 선택 가능)
  * 충전하지 않고 방치 시 **10% · 5%**에서 추가 재알림 (ON/OFF 가능)
  * 충전 후 기준+5%(예: 20%) 이상 회복되면 다음 방전을 위해 자동 초기화
* **Wi-Fi 전용 태블릿 & 유심(LTE/5G) 기기 모두 지원**:
  * **이메일(SMTP)**: Gmail · 네이버 · 다음/카카오 원터치 프리셋 + UTF-8 한글 메일 + 테스트 발송
  * **문자(SMS)**: 유심 장착 태블릿·스마트폰 자동 감지 및 장문(Multipart) 한글 문자 발송
  * 기기 이름을 자유롭게 지정할 수 있어 여러 대의 태블릿도 메일 제목으로 바로 구분 가능

---

## 개인정보 및 보안

* **외부 중계 서버 없음 · 광고 없음 · 추적 없음**
* 입력한 이메일 주소, SMTP 앱 비밀번호, 전화번호는 오직 **사용자 기기 내부(`SharedPreferences`)에만 저장**되며, 알림 발송 시 사용자가 지정한 SMTP 서버(예: `smtp.gmail.com:465`)와 암호화(TLS)로 직접 통신합니다.
* 전체 소스 코드가 MIT 라이선스로 공개되어 있어 누구나 직접 검증하고 빌드할 수 있습니다.

---

## 설치 및 사용 방법 (v1.0.0)

1. 태블릿/스마트폰 브라우저에서 아래 APK를 다운로드해 설치합니다:
   * 👉 **[tablet-battery-alert-v1.0.0.apk 바로 다운로드](https://github.com/freeanddream/tablet-battery-alert/raw/main/releases/tablet-battery-alert-v1.0.0.apk)**
2. 앱을 실행해 **알림 권한**을 허용하고, 화면 상단의 **[배터리 최적화 제외 허용]** 버튼을 눌러 주세요.
3. **이메일 자동 발송**에서 `Gmail` / `네이버` / `다음`을 선택하고 받는 메일, 보내는 계정, **앱 비밀번호**를 입력합니다.
   * Gmail: Google 계정 → 보안 → 2단계 인증 → **앱 비밀번호** 생성
   * 네이버: 네이버 메일 환경설정 → POP3/IMAP 사용 허용 → 내정보 보안에서 **앱 비밀번호** 생성
   * *(유심이 있는 기기라면 아래 **문자(SMS)**에 전화번호만 입력해 사용할 수도 있습니다.)*
4. **[테스트 메일 지금 보내기]**(또는 테스트 문자)로 정상 도착을 확인하면 설정 완료입니다.

---

## 소스 코드에서 직접 빌드하기

```bash
git clone https://github.com/freeanddream/tablet-battery-alert.git
cd tablet-battery-alert
gradle testDebugUnitTest assembleDebug
# 생성 위치: app/build/outputs/apk/debug/app-debug.apk
```

---

## 라이선스

[MIT License](LICENSE)
