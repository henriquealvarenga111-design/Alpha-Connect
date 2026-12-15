# Alpha Connect

<p align="center">
  <strong>Recursos extras e controles para o headset A'Gold FN-B48</strong><br>
  Aplicativo Android desenvolvido em Kotlin.
</p>

## Visão geral

O Alpha Connect reúne ferramentas de conexão Bluetooth, leitura de notificações e controle de mídia em uma interface com temas personalizáveis.

## Funcionalidades

### Conexão e headset
- Identificação de conexão e desconexão Bluetooth.
- Aviso por voz ao conectar o fone.
- Histórico de conexões, última desconexão e estatísticas básicas de uso.
- Diagnóstico de conectividade Bluetooth e saída de áudio.
- Atalho do leitor de notificações nas Configurações rápidas do Android.

### Leitor de notificações
- Leitura em voz alta de notificações enquanto a saída de áudio Bluetooth está ativa.
- Opções para anunciar o aplicativo e ler o conteúdo da mensagem.
- Ajuste da velocidade da fala.
- Filtro para ignorar notificações de mídia e controles de reprodução.
- Silenciamento temporário e configuração do aviso de conexão.

### Player e letras
- Exibição da faixa, artista e capa obtidos da sessão de mídia do Android.
- Controles de reproduzir/pausar, faixa anterior e próxima faixa, conforme suporte do player.
- Barra de progresso com tempo decorrido e duração.
- Busca na faixa pela barra de progresso quando o aplicativo de música disponibiliza essa ação.
- Busca de letras e sincronização por tempo quando há letras sincronizadas disponíveis.
- Rolagem manual das letras com retomada automática do acompanhamento.

### Interface e manutenção
- Navegação por abas com gesto lateral.
- Temas claro e escuro.
- Personalização da cor de destaque e dos botões.
- Verificação manual e periódica de atualizações, com download e instalação do APK.
- Apresentação inicial das permissões necessárias.

## Requisitos e permissões

- Android 9 (API 28) ou superior.
- Permissão Bluetooth para detectar o headset.
- Acesso às notificações do Android para ler notificações e consultar sessões de mídia. Essa autorização é concedida separadamente nas configurações do sistema.
- Permissão de notificações para avisos do aplicativo nas versões compatíveis do Android.

Alguns recursos dependem do suporte do aplicativo de música e do Android. A barra de progresso só permite avançar ou retroceder quando a sessão de mídia oferece suporte à busca na faixa. A disponibilidade de letras sincronizadas também varia conforme a música e o catálogo de letras.

## Download

A versão mais recente do APK de teste é publicada automaticamente na página **Releases**:

[Baixar a versão mais recente](https://github.com/henriquealvarenga111-design/fnb48-companion/releases/latest)

## Compilar

O projeto utiliza Gradle, JDK 17 e Android SDK.

1. Instale o [Android Studio](https://developer.android.com/studio) com o Android SDK.
2. Abra o repositório no Android Studio e aguarde a sincronização do Gradle.
3. Execute a tarefa `assembleDebug` ou inicie o workflow **Build Alpha Connect APK** na aba **Actions**.

O GitHub Actions compila o APK, publica o artefato e cria uma Release para builds de depuração.

## Estrutura do projeto

```text
app/
├── src/main/java/com/wantu/fnb48companion/
│   ├── MainActivity.kt                   # Interface, player, letras e configurações
│   ├── NotificationReaderService.kt     # Leitura de notificações e sessões de mídia
│   ├── NotificationReaderTileService.kt # Atalho nas Configurações rápidas
│   ├── BatteryVoiceReceiver.kt           # Registro auxiliar de eventos Bluetooth
│   └── UpdateCheckWorker.kt              # Verificação periódica de atualizações
├── src/main/res/                         # Layouts, ícones, temas e recursos
└── build.gradle.kts                      # Configuração do módulo Android
.github/workflows/workflow.yml            # Compilação e publicação automática
README.md                                 # Documentação do projeto
```

## Tecnologias

- Kotlin e Android SDK
- AndroidX AppCompat, Core e WorkManager
- Material Components
- Android MediaSession / MediaController
- Android TextToSpeech
- [LRCLIB](https://lrclib.net/) para busca de letras

## Limitações conhecidas

- O Alpha Connect não altera configurações internas do firmware do FN-B48.
- Não há implementação de modo de transparência de áudio nesta versão.
- Metadados, controles de reprodução, busca na faixa e letras dependem dos recursos disponibilizados pelos aplicativos e serviços Android.
