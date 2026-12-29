# S 아일랜드 1.0.0 · 갤럭시 S24 이상 전용

삼성 갤럭시 S24·S25·S26 계열 대상입니다. FE와 Edge를 포함합니다. 일본 통신사 코드는 Google Play에서 확인한 15종만 허용합니다. [모델 범위](docs/models.md)를 확인하세요. 앱·빠른 설정에서 알약을 켜고 끄고, 최대 세 활동을 함께 봅니다. 기본값은 OFF이며 앱 화면을 닫아도 서비스 연결 중에는 유지됩니다. 프로세스 종료·재부팅 시에는 OFF로 시작합니다.

**APK 받기:** [빌드·서명 안내](docs/actions.md) · `main`에 반영하거나 Actions → Build APK → Run workflow에서 `main`을 선택하면 Releases에 설치 파일이 게시됩니다. 성공한 릴리스가 있을 때 [최신 SIsland.apk](https://github.com/michgajgo/son/releases/latest/download/SIsland.apk)를 받으세요. 고정 키가 없으면 임시 서명 테스트판으로 게시합니다.

## 내 PC에서 APK 만들기

1. 압축을 풀고 [Android Studio](https://developer.android.com/studio)에서 `settings.gradle.kts`가 있는 `SIsland` 폴더를 엽니다. 첫 동기화에는 인터넷이 필요합니다.
2. SDK Manager에서 Android 16(API 36) SDK Platform과 Android SDK Build-Tools를 설치합니다. Gradle JDK 및 자바 도구 체인은 JDK 17을 사용합니다. 프로젝트의 Gradle Wrapper 8.13과 Android Gradle Plugin 8.11.1을 사용하세요. 명령줄은 `JAVA_HOME`을 JDK 17 경로로 설정하고 SDK 경로가 Android Studio에서 인식되는 상태에서 실행합니다.
3. 아래 중 해당하는 명령을 프로젝트 루트에서 실행합니다. Windows에서는 PowerShell을 사용합니다.

```powershell
.\gradlew.bat :core:test :app:assembleDebug
```

```sh
chmod +x gradlew
./gradlew :core:test :app:assembleDebug
```

4. 설치용 테스트 APK: `app/build/outputs/apk/debug/app-debug.apk`. 테스트 보고서: `core/build/reports/tests/test/index.html`. USB 디버깅을 켠 휴대폰을 연결하고 Android Studio에서 `app`을 선택해 실행해도 됩니다. 이미 설치된 다른 서명의 앱과 충돌한다면 서명을 확인하세요.
5. 배포용은 Android Studio의 **Build → Generate Signed Bundle / APK → APK → app → release**에서 본인의 서명키로 생성합니다. 서명키는 프로젝트와 분리하세요. Release는 기기 검사 우회가 없고 Debug와 패키지명이 다릅니다. Debug의 기기 우회는 이번 프로세스에만 적용되며 권한·실측 검사까지 건너뛰지는 않습니다.

## 휴대폰에서 사용하기

- 최초 실행 → 접근성의 설치된 앱에서 S 아일랜드 허용 → 알림 접근 허용 → 선택적으로 배터리 설정 → 설정 마치기 → 메인 스위치 ON. 접근성은 작은 창 표시와 앱·키보드 식별에 사용합니다. 창 목록을 사용하므로 시스템에서 화면 접근 권한을 안내하지만 노드·입력 내용은 조회하지 않습니다. 필요한 알림·미디어 정보는 메모리에서 처리합니다. 원문이나 앨범아트를 로그·파일에 기록하거나 네트워크로 보내지 않습니다.
- 직접 설치한 경우 제한된 설정 안내가 나타날 수 있습니다. 앱 출처를 확인한 후 앱 정보 → 더보기 → 제한된 설정 허용이 제공될 때만 선택합니다. 정책으로 차단되면 OFF 상태로 둡니다. [Android 공식 안내](https://support.google.com/android/answer/12623953?hl=ko)
- **빠른 설정에 추가**를 누릅니다. 직접 추가해야 하면 빠른 설정 편집에서 S 아일랜드를 배치합니다. 스위치와 타일은 같은 실행 상태를 사용합니다. 권한 회수·서비스 연결 실패 후 자동 재시작하지 않습니다. 권한 복구 후 다시 켜세요.
- 세로 화면에서 **카메라 미세 보정**으로 들어갑니다. 파란 선은 Android가 보고한 컷아웃 중심입니다. 물리 렌즈와 다를 수 있어 실제 화면을 보면서 조정하세요. X/Y ±20px, 너비·높이 50~180%, 곡률 0~100%를 지원합니다. OFF일 때는 미리보기만 바뀝니다. 보정값은 화면 해상도·밀도별로 이 기기에 저장합니다.
- 한 화면에서 Debug와 Release를 동시에 활성화하지 마세요. 두 앱의 권한과 설정은 별개입니다.

## 검증 범위

`core`의 JUnit 4 테스트 37개를 실행했습니다. 기기 판정, 위치·분리와 합체 범위, 상태 전이, 활동 큐, 재생 위치, 알림 보호, 자원 해제 등을 검사합니다. 독립 Kotlin 컴파일과 실제 Android 패키징은 다릅니다. APK 서명·설치 및 One UI 검증은 빌드 결과와 [기기 점검표](docs/checklist.md)로 확인하세요.

## 실제 동작과 한계

- 음악: 재생 중인 세션 하나를 우선 표시합니다. 현재 곡 이름, 제공된 내장 이미지의 축소본(최대 128px), 지원되는 재생·일시정지 버튼을 씁니다. 파형은 재생 상태에 반응하는 스프링 표시이며 실제 음량이나 마이크를 측정하지 않습니다. 스트리밍 이미지 URL을 요청하지 않습니다.
- 전화: 통화 알림의 CallStyle·카테고리·지원 동작으로 감지합니다. 발신자명·번호는 표시하지 않습니다. 발신 앱이 명시적으로 제공한 한국어·영어 받기/거절/종료 동작만 연결합니다. 시스템이 가리거나 동작을 제공하지 않으면 버튼을 생략합니다. 통화 시간은 알림이 시작 시각을 제공할 때 표시합니다.
- 삼성 시계: 타이머·스톱워치·울리는 알람을 감지합니다. 표준 크로노미터와 카운트다운 정보를 먼저 쓰고, 없으면 지원 시계 알림의 시간 형식을 해석합니다. 남은 시간을 알 수 없으면 숫자를 만들지 않고 활동 이름만 표시합니다. One UI 버전별 알림 형식·실제 호환성은 휴대폰 확인이 필요합니다.
- 통화 > 시계 > 진행형 > 미디어 순입니다. 2~3개 활동에서 마지막 항목은 옆 버블로 분리됩니다. 표시 설정에서 왼쪽·오른쪽·합치기를 선택하세요. 공간이 부족하면 자동으로 합칩니다. 탭으로 해당 앱을 열고, 길게 눌러 확장하고, 좌우로 대기 활동까지 순환합니다. 위로 밀거나 확장창 바깥을 눌러 닫습니다. 빈 알약은 입력을 받지 않으며 활성 활동의 창은 현재 모양의 외접 영역만 사용합니다.
- 확장: 음악 이전/다음·재생·탐색, 전화 받기/거절/종료·스피커·음소거, 시계 중지/재개/취소는 공급 앱이 허용한 명령만 표시합니다. 전화나 녹음을 직접 제어하는 특수 권한은 사용하지 않습니다. 앱 열기는 공급자의 실행 동작이나 실행 가능한 앱이 있을 때 동작합니다.
- 진행률: Android 16 ProgressStyle을 먼저 읽고 표준 진행률 및 지속 알림으로 대체합니다. [배달의민족](https://play.google.com/store/apps/details?id=com.sampleapp), [쿠팡이츠](https://play.google.com/store/apps/details?id=com.coupang.mobile.eats), [카카오맵](https://play.google.com/store/apps/details?id=net.daum.android.map), [네이버지도](https://play.google.com/store/apps/details?id=com.nhn.android.nmap) 등의 앱이 제공한 수치만 표시합니다. 목적지·주소는 추출하지 않습니다.
- 충전, 배터리 부족, 소리 모드, 블루투스 오디오 연결, 마이크 사용과 시스템의 녹화·핫스팟 알림을 짧게 표시합니다. 이어폰 잔량은 선택 권한을 허용하고 다시 켠 뒤 지원되는 헤드셋 신호가 온 경우에만 표시합니다. 마이크 사용 감지는 녹음 여부를 확정하지 않습니다. 통화나 확장 중에는 짧은 배너가 끼어들지 않습니다.
- 너비·높이·곡률·콘텐츠 투명도는 스프링으로 전환합니다. 타이머는 초 경계에서 갱신하고, 파형은 그리기 단계에서만 갱신하며, 창 크기가 바뀌는 동안만 레이아웃을 갱신합니다. 주사율은 시스템 정책에 따릅니다. Release에는 R8과 리소스 축소를 적용합니다. APK 크기·프레임 누락·메모리 누수는 별도 측정 대상입니다.
- 가로·화면 꺼짐·잠금·측정 불가 시 숨깁니다. 전체 화면과 게임, 키보드, 금융·인증 앱은 시스템이 전달하는 상태바·창 변경·앱 식별 신호에 의존하므로 누락될 수 있습니다. `표시와 개인정보 → 앱별 숨김`에서 직접 지정하세요. 일반 배너는 기본적으로 제목을 숨기고, 옵션을 꺼도 민감 앱과 인증번호 패턴을 차단합니다.
- 밀도별 보정·프리셋·제스처 감도·차단 목록은 앱 내부에만 저장합니다. 백업 한 개를 저장하고 초기화하거나 복원할 수 있습니다. 앱을 삭제하면 백업도 삭제됩니다. 자가 진단에는 모델, 컷아웃, 권한 4종, 최근 연결 여부만 표시합니다.

## 프로젝트 구성

- `core/src/main/kotlin/com/sisland/app`: device(정확한 모델 허용 목록), geometry(컷아웃과 알약 외접 상자), state(상태 전이·세션 수명), activity(우선순위 큐).
- `app/src/main/kotlin/com/sisland/app`: runtime(단일 StateFlow·권한), service(접근성·알림·타일), live(활동 신호·버튼·미디어 콜백), overlay(표시·정리), settings(보정 저장), ui(Compose 화면). 빌드 변형별 DeviceGate는 `app/src/debug`, `app/src/release`에 있습니다.
- `gradlew`, `gradlew.bat`, `gradle/wrapper`: [Gradle 8.13 공식 Wrapper](https://github.com/gradle/gradle/tree/v8.13.0) · [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0). 배포본 체크섬은 wrapper 설정에 고정했습니다.
