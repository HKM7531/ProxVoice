# proxvoice

Minecraft 26.3 Fabric 보이스 채팅 모드. 서버와 모든 플레이어에게 설치해야 하며 Fabric API가 필요합니다.
음성은 게임 접속을 그대로 사용하므로 별도 포트가 필요 없습니다.

지역·거리 모드에서는 말하는 사람이 있는 방향(좌우)에서 더 크게 들립니다.

## 키

| 키 | 기능 |
|---|---|
| `V` | 설정 창 (마이크 게이지, 입력·출력 기기, 입력 강도, 말 감지 기준, 플레이어별 음량) |
| `M` | 마이크 켜기/끄기 (처음에는 꺼져 있습니다) |
| `N` | 헤드셋 켜기/끄기 |

## 서버 명령어 (관리자 권한)

| 명령어 | 기능 |
|---|---|
| `/proxvoice` | 현재 설정 확인 |
| `/proxvoice mode global` | 거리·차원 관계없이 모두에게 같은 음량 |
| `/proxvoice mode area` | 최대 거리 안에서 같은 음량 |
| `/proxvoice mode distance` | 최대 거리 안에서 멀수록 작게 (기본값) |
| `/proxvoice maxdistance 48` | 최대 거리(블록) |

## 빌드

JDK 25가 필요합니다. 결과물은 `build/libs`에 생깁니다.

```
./gradlew build
```

[Concentus](https://github.com/lostromb/concentus) (Opus 코덱)를 jar에 포함합니다.

## 라이선스

[MIT](LICENSE). v1.1.0까지 배포된 버전은 이전 조건(All Rights Reserved)이 그대로 적용됩니다. 포함된 Concentus는 자체 라이선스를 따릅니다.
