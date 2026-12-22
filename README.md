# CleanTube

Cliente Android nativo para YouTube construído em **Kotlin + Jetpack Compose + Material 3**, focado em uma experiência limpa, rápida, **100% sem anúncios** e **sem YouTube Shorts**.

## Recursos

- **Zero YouTube Shorts (3 camadas de bloqueio):**
  - **Extração / Repositório:** ignora abas `SHORTS`, prateleiras `reelShelfRenderer`, `shortsLockupViewModel` e URLs `/shorts/` (`ShortsFilter`), com bloqueio opcional para vídeos `≤ 60s`.
  - **Interface:** sem aba Shorts, sem carrosséis verticais, sem Remix, sem Cast e sem botão `+` de upload.
  - **Deep Links:** intercepta links `youtube.com` / `youtu.be` e `/shorts/{id}` (abrir no player horizontal tradicional, perguntar ou bloquear).
- **Reprodução sem anúncios com AndroidX Media3 (ExoPlayer):**
  - Streaming direto via **NewPipeExtractor** (os cookies de login nunca são enviados ao extrator de streams).
  - **Segundo plano e tela desligada** via `MediaSessionService` em foreground + `WAKE_LOCK` + controles na tela de bloqueio.
  - **Picture-in-Picture (PiP)**, MiniPlayer com gesto de deslizar para minimizar, duplo toque `±10s`, seekbar customizada, seleção de qualidade/resolução, legendas (CC) e velocidade (`0.5x` a `2x`).
- **Login opcional na conta do YouTube:**
  - Sincroniza recomendações personalizadas na aba **Tudo** (incluindo rotação de vídeos inéditos ao puxar para atualizar), inscrições, likes/dislikes e perfil real.
  - Parser atualizado para `lockupViewModel` e `ytInitialData` / InnerTube `browse` (`SAPISIDHASH`).
- **Persistência local & Privacidade:**
  - **Room** (inscrições locais, histórico com progresso assistido, playlists personalizadas, *Assistir mais tarde*, *Vídeos marcados com gostei*, histórico de buscas).
  - **DataStore** (tema escuro/claro/sistema, qualidade padrão, reprodução automática, filtros anti-distração).
  - Exportação/importação de backup JSON local e importação de inscrições do **Google Takeout (CSV/JSON)**.

## Segurança e Privacidade

- `android:allowBackup="false"` — sessões e cookies locais não são incluídos no backup automático do sistema/ADB.
- `android:usesCleartextTraffic="false"` — tráfego apenas via HTTPS.
- `WebView` de login restrito a domínios HTTPS oficiais do Google/YouTube, com `allowFileAccess = false`, `allowContentAccess = false` e `setSupportMultipleWindows(false)`.
- Logs de diagnóstico habilitados apenas em builds de debug (`BuildConfig.DEBUG`).
- Nenhum token, chave de API ou credencial armazenado no código-fonte.

## Stack

- **Kotlin** (Coroutines + Flow)
- **Jetpack Compose** + Material 3 + Navigation Compose
- **Hilt** + KSP
- **AndroidX Media3 (ExoPlayer + MediaSessionService)**
- **Room** + **DataStore Preferences**
- **Coil 3** + **OkHttp**
- **NewPipeExtractor** (via JitPack)
- Idioma padrão: **Português do Brasil (`pt-BR`)**

## Como compilar e testar

Requisitos: JDK 17 e Android SDK (`platforms;android-36`, `build-tools;36.0.0`).

```bash
# Executar testes unitários
./gradlew testDebugUnitTest

# Gerar APK de debug
./gradlew assembleDebug
```

O APK será gerado em `app/build/outputs/apk/debug/app-debug.apk`.

## Download

Baixe a versão mais recente na aba [**Releases**](https://github.com/jandantas/CleanTube/releases).
