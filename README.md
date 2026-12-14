# FN-B48 Companion App

Aplicativo Android para o fone gamer A'Gold FN-B48.

## 📱 O que o app faz

| Função | Descrição |
|--------|-----------|
| **Leitor de Notificações** | Lê mensagens do WhatsApp, Telegram, etc. no seu FN-B48 via voz TTS |
| **Modo Transparência** | Amplifica som ambiente pelo microfone do celular e toca no fone usando baixa latência |
| **Localizador (Find My Buds)** | Toca um alarme estridente de 2200 Hz para achar o fone perdido |
| **Bateria falada** | Anuncia a bateria do fone ao conectar |

## 📦 Como compilar o APK

### Passo 1: Instalar Android Studio
1. Baixe o Android Studio de: https://developer.android.com/studio
2. Instale com opções padrão (inclui JDK 17 e SDK)

### Passo 2: Abrir o projeto
1. Abra o Android Studio
2. File → Open → selecione esta pasta (AndroidFN-B48)
3. Aguarde o Gradle sincronizar (pode demorar 2-3 minutos)

### Passo 3: Gerar o APK
1. Build → Build Bundle(s) / APK(s) → Build APK(s)
2. Ao final, clique em "locate" para encontrar o arquivo
3. O APK será em: `app/build/outputs/apk/release/app-release.apk`

### Passo 4: Transferir para o Galaxy A57
1. Copie o APK para o celular:
   - USB: conecte e copie para pasta "Downloads"
   - Ou use Google Drive/WhatsApp

### Passo 5: Instalar no Galaxy A57
1. Abra "Meus arquivos" → "Downloads" → toe no APK
2. O Android pedirá permissão para instalar apps desconhecidos → Ative
3. Confirme instalação

## ⚙️ Configuração inicial

Ao abrir o app:
1. **Permissões necessárias**: Conceda Bluetooth, Microfone e Notificações
2. **Leitor de notificações**: Ative nas "Configurações do Android → Aplicativos → FN-B48 Companion → Permissões → Notificações"
3. **Conectar o FN-B48** via Bluetooth normalmente nas configurações do celular

## 🔧 Estrutura do projeto

```
AndroidFN-B48/
├── app/                     # Código do app
│   ├── src/main/java/com/wantu/fnb48companion/
│   │   ├── MainActivity.kt          # Interface principal
│   │   ├── TransparencyService.kt   # Serviço de transparência
│   │   ├── NotificationReaderService.kt  # Leitor de notificações
│   │   └── BatteryVoiceReceiver.kt  # Receptor de conexão
│   └── src/main/res/
│       ├── layout/activity_main.xml   # Layout da tela
│       └── values/strings.xml         # Textos do app
├── app/build.gradle.kts     # Configuração Gradle
├── gradle.properties        # Propriedades Gradle
├── settings.gradle.kts      # Configurações do projeto
└── README.md                # Este arquivo
```

## 📋 Funções implementadas

### 1. Bateria falada (TTS)
- Detecta conexão do FN-B48 via Bluetooth
- Usa Android TextToSpeech em português do Brasil
- Anuncia: "Fone conectado. Bateria em 85 por cento."

### 2. Leitor de notificações
- Serviço `NotificationListenerService`
- Filter: WhatsApp, Telegram, Instagram
- Voz: "Mensagem de [contato] no WhatsApp: [texto]"

### 3. Modo Transparência
- Serviço foreground com microfone
- Bypass de áudio direto via AudioRecord/AudioTrack
- Latência ~50ms (óptimo para gaming)

### 4. Localizador
- Alarme de 2200 Hz com ToneGenerator
- Pulsos de 400ms ON / 300ms OFF
- Volume máximo até parar ou desconectar

## 🗑️ Limpeza

Para remover todo o ambiente de compilação:
- Apague a pasta `AndroidFN-B48` da sua Área de Trabalho
- Ou execute `desinstalar_tudo.bat`

## 📞 Suporte

Qualquer dúvida sobre:
- Configuração do Bluetooth
- Permissões do Android
- Compilação do APK

Estou à disposição!