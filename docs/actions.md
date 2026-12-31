# GitHub Actions로 APK 받기

## 첫 실행

1. 압축 안 **SIsland 폴더의 내용 전체**를 저장소 루트에 반영합니다. 저장소 루트에 `gradlew`, `app`, `core`, `gradle/wrapper/gradle-wrapper.jar`, 숨김 폴더 `.github/workflows/build-apk.yml`이 함께 있어야 합니다. ZIP 파일 그대로 올리거나 워크플로만 복사하면 빌드할 수 없습니다.
2. 같은 저장소의 병합 요청에서는 고정 서명 키를 사용하지 않고 테스트용 APK와 보고서만 만듭니다. `main`에 병합되면 자동으로 릴리스를 만듭니다. 다시 만들려면 저장소의 **Actions → Build APK → Run workflow**에서 `main`을 고릅니다. GitHub Actions가 꺼져 있거나 조직에서 쓰기 권한을 막으면 저장소 관리자가 허용해야 합니다.
3. 성공하면 **Releases → 최신 릴리스 → SIsland.apk**를 휴대폰에 받습니다. 기본 브랜치의 새 릴리스가 한 번 게시된 후 이 저장소에서 쓸 수 있는 주소 형식은 `https://github.com/michgajgo/son/releases/latest/download/SIsland.apk`입니다. 아직 게시된 파일을 확인한 주소가 아닙니다. 비공개 저장소는 접근 권한과 로그인이 필요합니다.
4. 실행 화면의 **Artifacts**에서 `SIsland-release`를 받아 압축을 풀면 `SIsland.apk`가 있습니다. `SIsland-debug`와 `unit-test-report`는 별도로 남고, 병합 요청에는 `android-lint-report`도 남습니다. 실행 요약에서 두 파일의 크기와 SHA-256, 서명 검증 단계에서 서명 결과를 확인하세요. 기본 브랜치 이외의 실행은 테스트용 아티팩트만 만듭니다. 기본 브랜치의 릴리스가 막혀도 빌드가 성공했으면 아티팩트에서 받을 수 있습니다.

## 서명 방법

| 키 상태 | 설치 결과 |
|---|---|
| Secrets 4개 모두 없음 | Debug(`.debug`)와 최적화된 테스트 Release(`.testrelease`)가 실행별 임시 키로 서명됩니다. Releases에는 기기 우회가 없는 테스트 Release가 올라갑니다. |
| 기본 브랜치에 4개 모두 설정 | `com.sisland.app`이 고정 키로 서명됩니다. 이전 정식판과 같은 키와 패키지, 더 높은 버전 코드로 업데이트할 수 있습니다. |
| 키 일부만 설정 또는 잘못된 값 | 잘못된 키로 배포하지 않도록 Release 단계가 실패합니다. 앞서 성공한 Debug는 별도 아티팩트로 받습니다. |

임시 키는 다른 실행에서도 같다고 보장할 수 없습니다. 다른 서명의 동일한 패키지를 교체하려면 기존 테스트판 삭제가 필요할 수 있으며 이때 설정이 지워집니다. 테스트와 정식판은 패키지가 다르므로 동시에 켜지 마세요. 고정 키가 있다면 첫 정식 설치부터 그 키를 쓰세요. 버전 코드는 실행 번호에 1000을 더합니다. 태그는 `v1.0.0-build.실행번호.시도번호`입니다. 이전 버전 코드가 더 높다면 기준값을 조정하세요.

## 고정 키 등록

1. 기존에 배포한 앱이 있다면 **동일한 서명키**를 사용합니다. 처음이라면 Android Studio → Build → Generate Signed Bundle / APK → APK → Create new로 `.jks` 키를 만들고 안전하게 별도 백업합니다. 키 파일과 비밀번호를 저장소, 이슈, 채팅, 실행 로그에 넣지 마세요.
2. 로컬 PC에서 키 파일을 한 줄 Base64로 변환해 클립보드로 복사합니다. Base64도 키 원본처럼 취급하고 등록 후 클립보드를 지웁니다.

Windows PowerShell:
```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path .\island.jks).Path)) | Set-Clipboard
```

macOS:
```sh
base64 < island.jks | tr -d '\n' | pbcopy
```

3. GitHub 저장소 → **Settings → Secrets and variables → Actions → New repository secret**에 다음 4개를 등록합니다.

| 이름 | 값 |
|---|---|
| `ISLAND_KEYSTORE_BASE64` | 키 파일의 한 줄 Base64 |
| `ISLAND_STORE_PASSWORD` | 키 저장소 비밀번호 |
| `ISLAND_KEY_ALIAS` | 키 별칭 |
| `ISLAND_KEY_PASSWORD` | 해당 키 비밀번호 |

4. 기본 브랜치의 변경 권한을 신뢰할 수 있는 사람으로 제한합니다. 다시 실행하고 **Release** 표기와 서명 검증 단계를 확인합니다. 워크플로는 키를 임시 경로에만 복원하고 종료 시 제거합니다. 로컬 빌드는 Android Studio의 서명 마법사를 사용하거나 `ISLAND_KEYSTORE`에 키 파일의 절대 경로를 설정하고 나머지 3개 값을 로컬 환경 변수로 제공합니다.

참고: [GitHub Actions Secrets](https://docs.github.com/en/actions/security-for-github-actions/security-guides/using-secrets-in-github-actions) · [Android 앱 서명](https://developer.android.com/studio/publish/app-signing)
