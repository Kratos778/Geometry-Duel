# Geometry Duel – Android (Kotlin)

APK nativo em **Kotlin** que carrega o jogo completo (HTML5) num WebView fullscreen.

## O que inclui

- Lobby com **5 mapas**
- Power-ups (Bola Dupla, Lentidão, Escudo, Pontos x2)
- Morte súbita
- Dual player local (um de cada lado)
- Orientação landscape forçada
- Immersive mode (sem barras do sistema)
- Compatível **Android 6.0+** (API 23) – 32 e 64 bit

## Package

`com.elizier.geometryduel`

## Como gerar o APK

### No GitHub (recomendado)
1. Vai a **Actions**
2. Corre o workflow **Build APK**
3. Descarrega o artifact `GeometryDuel-debug`

### Localmente
```bash
./gradlew assembleDebug
# APK em: app/build/outputs/apk/debug/
```

## Controlos no jogo

- **P1 (esquerda)**: Joystick + PULL + REPEL
- **P2 (direita)**: Joystick + PULL + REPEL

---

Autor: Elizier Dias  
Repo: https://github.com/Kratos778/Geometry-Duel
