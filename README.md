# 🎄 메리크리 (MerryCri) — 친구의 편지로 자라는 크리스마스 트리

**팀 함박산타** · 모바일 프로그래밍 3인 팀 프로젝트 · 개발 기간 2026-11-11 ~ 2026-11-29

> 친구가 써 준 편지가 장식이 되어 내 트리에 달리고, 편지가 모일수록 트리가 자랍니다.
> 편지는 **크리스마스(12/25 0시)에 열리고**, 편지를 써 준 친구끼리는 내 트리의 미니게임으로 점수를 겨룹니다.

| 저장소 | 내용 |
| --- | --- |
| **merrycri-client** (여기) | 안드로이드 앱 |
| [merrycri-server](https://github.com/hambaksanta/merrycri-server) | Firebase 보안 규칙, 데이터 구조([DATA_MODEL.md](https://github.com/hambaksanta/merrycri-server/blob/main/docs/DATA_MODEL.md)), 예시 데이터 |

---

## 1. 앱 소개

크리스마스 롤링페이퍼를 **자라는 트리**로 바꾼 앱입니다.

1. 처음 켜면 닉네임을 정하고 내 트리(Lv1 앙상한 나무)와 **친구 코드**를 받습니다.
2. 친구 코드를 주고받아 친구를 추가하고, 친구 트리에 **엽서 편지**를 남깁니다. 편지 한 통이 장식 하나가 됩니다.
3. 받은 편지가 쌓이면 트리가 **5단계**로 자라고, 하늘·날씨·소품도 함께 바뀝니다.
4. 받은 편지는 **12/25 0시 전까지 잠겨 있고**, 크리스마스가 되면 우체통에서 열어 읽습니다.
5. 친구 트리에 편지를 한 번이라도 쓰면 그 트리의 **선물 벽돌깨기** 리더보드에 도전할 수 있습니다.

### 트리 성장 단계

| 단계 | 이름 | 받은 편지 수 | 장식 자리 | 분위기 |
| --- | --- | --- | --- | --- |
| Lv1 | 앙상한 나무 | 0 ~ 2통 | 3 | 눈이 가장 많이 내리는 추운 낮 |
| Lv2 | 새싹 트리 | 3 ~ 7통 | 5 | 조금 따뜻해진 하늘 |
| Lv3 | 겨울 트리 | 8 ~ 15통 | 8 | 자라는 트리 |
| Lv4 | 빛나는 트리 | 16 ~ 27통 | 12 | 저녁, 반짝이는 별 |
| Lv5 | 세계수 | 28통 ~ | 15 | 밤하늘, 물결치는 오로라 |

트리가 꽉 차면 다음 단계로 자라고, 지난 단계 트리는 그때 달린 편지 그대로 **앨범처럼** 남아 ← → 로 넘겨 볼 수 있습니다.

## 2. 주요 기능

하단 탭 4개(**트리 · 친구 · 미니게임 · 설정**)로 구성됩니다.

### 🎬 첫 화면 · 시작하기
- 스플래시의 편지 트리 아이콘에서 이어지는 **인트로 연출**: 봉투 속 트리가 땅에 뿌리내리고, 우체통에서 날아온 편지를 맞을 때마다 Lv1 → Lv5로 자랍니다.
- 눈보라가 화면을 덮었다가 걷히면서 내 트리 탭으로 자연스럽게 넘어갑니다.
- 신규 사용자는 **Firebase 익명 로그인** 후 닉네임만 정하면 바로 시작합니다 (회원가입 없음).
- 처음 한 번 **튜토리얼**이 화면의 각 요소를 비추며 설명합니다 (설정에서 다시 보기 가능).

### 🎄 트리 탭 (내 트리)
- 단계별 하늘·눈·별·오로라·트리 흔들림·전구 깜빡임·장식 살랑임 등 **직접 그린 애니메이션 장면**.
- 맨 위 **넘김 시계(플립 카드)** 로 크리스마스까지 남은 일·시·분·초를 보여줍니다.
- 받은 편지 수에 따라 트리 단계·장식·진행바가 **실시간**으로 바뀌고, 자랐을 때는 성장 연출을 보여줍니다.
- 장식이나 우체통을 누르면 **받은 편지**가 열립니다. 12/25 전에는 잠금 안내(D-day), 이후에는 우표 엽서 목록 → 누르면 엽서가 빙글 뒤집혀 편지 내용이 나옵니다.
- 오른쪽 위 **순위**: 친구들이 내 트리에서 낸 미니게임 최고점.
- 왼쪽 위 **알림함**: 새 편지·트리 성장·새 친구·새 최고점·D-day·편지 열림 소식을 모아 봅니다.

### 👫 친구 탭
- **내 친구 코드**를 보여주고, 공유 버튼으로 메신저 등에 바로 보낼 수 있습니다.
- 친구 코드로 친구 추가.
- 친구 카드마다 트리 그림·레벨·그 트리의 미니게임 1등 점수 말풍선, **편지 쓰기**·**게임하러 가기** 버튼.
- 카드를 누르면 **친구 트리 구경**: 지난 단계 트리까지 넘겨 보고, 내가 쓴 장식은 불빛으로 표시되어 누르면 내가 보낸 편지를 다시 읽을 수 있습니다.

### ✉️ 편지 쓰기
실제 엽서를 쓰듯이 한 화면에서 세 단계로 진행합니다.
1. **장식 고르기** — 방울·별·사탕·눈송이·선물·종 중 하나
2. **엽서 색 고르기** — 5가지
3. 엽서가 뒤집히면 **글씨체**(2가지)를 고르고 줄 그은 칸에 편지를 씁니다.

- 친구 한 명에게 **하루 한 통**만 쓸 수 있습니다.
- 보낸 편지는 서버 규칙상 받는 사람만 읽을 수 있어서, 보낸 사람 폰에는 **Room**으로 사본을 남겨 둡니다.

### 🎁 미니게임 · 리더보드
- **선물 벽돌깨기**: 60초 제한 · 목숨 3개 · 공 2개 동시 진행 · 일반 상자 10점 / 황금 상자 30점. 모든 벽돌을 깨면 보너스 점수와 함께 새 보드가 나오고 공이 빨라집니다.
- 하단 탭에서 바로 들어가면 **연습 모드**(점수 저장 안 함), 친구 트리에서 들어가면 **경쟁 모드**로 그 트리 리더보드에 최고점이 기록됩니다.
- 리더보드는 1~3위를 **시상대**로, 4위부터는 목록으로 보여주고 내 순위를 강조합니다.
- 편지를 한 번도 쓰지 않은 친구 트리의 게임은 잠겨 있습니다.

### 🔔 알림
- WorkManager로 앱이 꺼져 있어도 **15분마다** 트리 소식(단계 상승, 새 편지, 새 친구, 새 최고점)을 확인해 로컬 알림을 보냅니다.
- 크리스마스 **D-7·D-1 저녁 8시** 알림, **12/25 0시 편지 열림** 알림.
- 알림 권한을 꺼 두어도 앱 안 알림함에는 남습니다.

### ⚙️ 설정
- 닉네임 변경, 배경음악·효과음 켜기/끄기와 크기 조절 (DataStore에 저장)
- 튜토리얼 다시 보기
- 트리 삭제 (내 트리·받은 편지·친구 목록 삭제 후 새로 시작)

### 그 밖에
- 크리스마스 BGM 7곡 자동 셔플 재생, 상황별 효과음, 진동 피드백
- 서버 연결이 끊기면 '인터넷 연결이 불안정해요' 안내 후 다시 연결되면 이어서 전송
- 한글이 낱말 중간에서 끊기지 않게 줄바꿈 처리, 기기에서 애니메이션을 끄면 정지 화면으로 표시

## 3. 기술 스택

| 분류 | 사용 기술 |
| --- | --- |
| 언어 · 빌드 | Kotlin 2.2.20, AGP 8.11.1, Gradle Version Catalog (`gradle/libs.versions.toml`) |
| SDK | minSdk 26 (Android 8.0) · targetSdk / compileSdk 36 |
| 화면 | AppCompat, Fragment, Navigation Component, RecyclerView, ConstraintLayout, Material Components, ViewBinding, 커스텀 View(Canvas) |
| 구조 | ViewModel + Kotlin Coroutines / Flow |
| 서버 | Firebase Authentication(익명 로그인), Firebase Realtime Database |
| 로컬 저장 | Room (보낸 편지 사본, 게임 기록), DataStore Preferences (설정) |
| 백그라운드 | WorkManager (트리 소식 확인, D-day·편지 열림 알림) |
| 미디어 | Media3 ExoPlayer (BGM), SoundPool (효과음), Vibrator (진동) |
| CI | GitHub Actions — PR마다 `assembleDebug` 빌드, APK를 Artifacts로 보관 |

## 4. 프로젝트 구조

```
app/src/main/java/com/hambaksanta/merrycri/
├── MainActivity.kt          단일 Activity, 하단 탭과 Fragment 전환
├── MerryCriApp.kt           앱 전체 공통 서비스
├── core/
│   ├── audio/               BGM·효과음 (AudioManager)
│   └── sensor/              진동 (Haptics)
├── data/
│   ├── FirebaseRepository   Firebase 진입점 (화면은 이 클래스로만 DB 사용)
│   ├── model/               UserProfile · FriendProfile · Letter · Ornament · Score
│   ├── room/                보낸 편지 사본 · 게임 기록 (Room)
│   └── *Store.kt            설정 · 알림 · 트리 단계 로컬 저장
├── notify/                  알림 채널, WorkManager 작업, 알림함, 시연 메뉴
└── ui/
    ├── intro/               첫 화면 연출
    ├── onboarding/          닉네임 설정
    ├── tree/                내 트리 장면·엽서·알림함·튜토리얼·카운트다운
    ├── friends/             친구 목록·추가·코드 공유
    ├── letter/              편지 쓰기, 친구 트리 구경, 보낸 편지 보기
    ├── game/                선물 벽돌깨기 (BreakoutView)
    ├── leaderboard/         친구 트리 미니게임 순위
    ├── settings/            설정
    └── common/              연결 상태 안내, 줄바꿈·여백 도우미
```

### 데이터 구조 (Firebase Realtime Database)

| 경로 | 내용 |
| --- | --- |
| `users/{uid}` | 닉네임, 친구 코드 |
| `friendCodes/{code}` | 친구 코드 → uid |
| `friends/{uid}/{friendUid}` | 친구 목록 |
| `letters/{recipientUid}/{letterId}` | 편지 내용·엽서 색·글씨체 (받는 사람만, 12/25 이후에만 읽기 가능) |
| `ornaments/{ownerUid}/{writerUid}` | 친구별 마지막 장식 (하루 한 통 제한·게임 자격) |
| `ornamentLog/{ownerUid}/{letterId}` | 편지 한 통마다 장식 하나 (트리 단계·앨범 계산) |
| `scores/{ownerUid}/{writerUid}` | 그 트리의 미니게임 최고점 |
| `config/openAt` | 편지가 열리는 시각 |

자세한 필드와 보안 규칙은 [merrycri-server](https://github.com/hambaksanta/merrycri-server)를 참고하세요.

## 5. 실행 방법

1. Android Studio → **File → New → Project from Version Control** → `https://github.com/hambaksanta/merrycri-client.git`
2. Gradle Sync가 끝날 때까지 기다립니다.
3. Device Manager에서 **Google Play** 이미지가 들어간 AVD(API 34 이상 권장)를 만들고 ▶ Run 합니다.

- Firebase 설정 파일(`app/google-services.json`)은 저장소에 포함되어 있어 별도 설정 없이 서버에 연결됩니다. (API 키는 비밀 값이 아니며, 데이터 보호는 서버 저장소의 DB 보안 규칙이 맡습니다.)
- 빌드된 APK는 GitHub의 **Actions → Android 빌드 → Artifacts**에서도 받을 수 있습니다 (7일 보관).

### 시연·테스트 팁
- **친구·실시간 기능**: AVD 두 대를 동시에 실행해 서로 친구 추가 후 편지를 주고받습니다.
- **12/25 전에 편지 열람 보기**: 트리 탭을 **길게 누르면** 시연 메뉴가 열립니다. 현재 시각을 복사해 테스트 DB의 `config/openAt`에 넣으면 바로 열람 화면을 볼 수 있습니다. '1분 뒤 테스트 알림'도 여기서 예약할 수 있습니다.

## 6. 팀 구성과 역할

| 이름 | 역할 | 주요 담당 |
| --- | --- | --- |
| **A 박지우** | 트리 · 디자인 (보이는 것) | 첫 화면 연출, 트리 탭 장면·애니메이션, 엽서 디자인, 알림함·튜토리얼, 색·글꼴·그림 리소스 |
| **B 조온유** | 데이터 · 친구 · 시스템 (연결되는 것) | `MainActivity`, Firebase·Room 데이터 계층, 온보딩, 친구 목록, 로컬 알림, merrycri-server 저장소 |
| **C 유수민** | 편지 · 게임 · 리더보드 (참여하는 것) | 편지 쓰기, 친구 트리 구경, 선물 벽돌깨기, 리더보드, 사운드 연결 |

### 협업 방식
- 브랜치: `dev`(매일 작업) / `main`(발표·제출용). 둘 다 직접 push를 막고 **모든 변경은 PR로만** 합쳤습니다.
- PR마다 GitHub Actions 빌드 통과 + 팀원 1명 승인 후 Squash and merge.
- 커밋·PR 제목 규칙: `타입: [담당] 내용` (예: `FEAT: [C] 편지 쓰기 화면 레이아웃`), 타입은 `FEAT` `FIX` `DESIGN` `ASSET` `REFACTOR` `DOCS` `CHORE`.
- 자세한 규칙: [CONTRIBUTING.md](CONTRIBUTING.md)

## 7. 출처와 라이선스

### 그림
트리·하늘·장식·우체통·아이콘 등 `res/drawable`의 그림 82개는 모두 팀이 직접 만든 **XML 벡터**입니다.

### 글꼴 (`res/font`)

| 파일 | 글꼴 | 출처 | 라이선스 |
| --- | --- | --- | --- |
| ownglyph_younglong.ttf | 온글잎 영롱체 | (출처 기입) | (라이선스 기입) |
| griun_dujundujun.ttf | 두준두준체 | (출처 기입) | (라이선스 기입) |
| ef_jejudoldam.otf | 제주돌담체 | (출처 기입) | (라이선스 기입) |
| memoment_kkukkukk.otf | 메모먼트 꾹꾹체 | (출처 기입) | (라이선스 기입) |

### 배경음악 (`res/raw/bgm_*.mp3`, 7곡)

모두 Pixabay에서 받았으며 Pixabay Content License(상업적 이용 가능, 출처 표기 불필요)입니다.

| 파일 | 원본 제목 (제작자) |
| --- | --- |
| bgm_01.mp3 | [Christmas Party Time — BFCMUSIC](https://pixabay.com/users/bfcmusic-16674938/) |
| bgm_02.mp3 | [Festive Christmas Music — BFCMUSIC](https://pixabay.com/users/bfcmusic-16674938/) |
| bgm_03.mp3 | [Christmas Spirit — SOULFULJAMTRACKS](https://pixabay.com/music/search/christmas/) |
| bgm_04.mp3 | [Christmas Cheerful — SOULFULJAMTRACKS](https://pixabay.com/music/search/christmas/) |
| bgm_05.mp3 | [Christmas Melody — SOULFULJAMTRACKS](https://pixabay.com/music/search/christmas/) |
| bgm_06.mp3 | [Christmas — VIBEHORN](https://pixabay.com/music/search/christmas/) |
| bgm_07.mp3 | [Magic Christmas Holiday — VIBEHORN](https://pixabay.com/music/search/christmas/) |

### 효과음 (`res/raw/sfx_*.ogg`, 18개)

Pixabay Sound Effects에서 받아 0.2~2초로 자르고 모노 44.1kHz OGG(Vorbis)로 변환했습니다. Pixabay Content License(상업적 이용 가능, 출처 표기 불필요)입니다.

| 파일 | 용도 | 원본 제목 (제작자) |
| --- | --- | --- |
| sfx_snow_step.ogg | 눈 밟기 | [Footsteps in the Snow](https://pixabay.com/sound-effects/nature-footsteps-in-the-snow-499652/) (DRAGON-STUDIO) |
| sfx_bell.ogg | 방울 딸랑 | Bells Jingling (DRAGON-STUDIO) |
| sfx_paper.ogg | 종이 바스락 | Paper Rustle (freesound_community) |
| sfx_ribbon.ogg | 리본 묶기 | Moving fabric (freesound_community) |
| sfx_bell_ring.ogg | 종소리 | Ding (DRAGON-STUDIO) |
| sfx_sip.ogg | 홀짝 | Drink Sip and Swallow (freesound_community) |
| sfx_crunch.ogg | 바삭 | Bite potato chips (freesound_community) |
| sfx_snap.ogg | 똑 | Snap Sound (SoundReality) |
| sfx_whoosh.ogg | 휙 | Simple Whoosh (DRAGON-STUDIO) |
| sfx_thud.ogg | 퍽 | Thud Sound Effect (DRAGON-STUDIO) |
| sfx_sled_slide.ogg | 썰매 미끄러짐 | Sledding on Snow (SSPsurvival) |
| sfx_crackle.ogg | 장작 타닥 | Crackle Fireplace Campfire (CapaholiczSFX) |
| sfx_wind.ogg | 바람 | Wind Gust (DRAGON-STUDIO) |
| sfx_button.ogg | 버튼 | UI Button Click (Universfield) |
| sfx_hanger.ogg | 옷걸이 딸깍 | Hangers Sliding On Metal (mrjutsumaster) |
| sfx_chime.ogg | 종소리(차임) | Clear Bell Chime (Universfield) |
| sfx_chew.ogg | 씹기 | Chewing a cracker (freesound_community) |
| sfx_storm_bells.ogg | 눈보라 방울 소리 | (출처 기입) |

## 8. AI 활용 범위

이 프로젝트는 AI(Claude)로 코드 초안을 만들고, 팀원이 직접 실행·수정·검토한 뒤 PR 리뷰를 거쳐 반영했습니다.
AI에게 작업을 맡길 때 쓴 공통 지침은 [docs/AI_PROMPT.md](docs/AI_PROMPT.md)에 있습니다.
