# Guia Rápido - Instalar FN-B48 Companion no seu Galaxy A57

## Se você NÃO tem Android Studio instalado

**Passo 1:** Baixe Android Studio
- Acesse: https://developer.android.com/studio
- Clique em "Download Android Studio"
- Instale com opções padrão (JDK 17 + SDK integrado)

**Passo 2:** Abrir o projeto
- Abra o Android Studio
- Clique em "Open an existing project"
- Navegue até esta pasta e clique em "OK"
- Aguarde 2-5 minutos para o Gradle baixar dependências

**Passo 3:** Compilar
- Menu superior: `Build → Build APK(s)`
- Aguarde terminar (1-2 minutos)
- Ao final, clique em "INSTALL" ou "locate"

## Se você tem Android Studio mas o build falha

O problema mais comum é a licença do SDK. Quando o Gradle perguntar:
```
Do you accept the license 'android-sdk-license...' ?
```
Pressione `y` e Enter.

## Transferir APK para o Galaxy A57

1. No Android Studio, localize o APK:
   `app/build/outputs/apk/debug/app-debug.apk`

2. Conecte o celular via USB
   - Ative "Debug USB" nas opções de desenvolvedor
   - No PC, copie o APK para a pasta "Downloads" do celular

3. Instalar:
   - Abra "Arquivos" ou "My Files"
   - Vá para "Downloads"
   - Toque no arquivo `app-debug.apk`
   - Na tela seguinte, toque "Instalar"
   - Acesse "Configurações → Apps → FN-B48 Companion → Notificações" e habilite "Mostrar na tela de bloqueio"

## Testar as funções

1. Conecte o FN-B48 via Bluetooth (Configurações → Bluetooth)
2. Abra o app "FN-B48 Companion"
3. Pressione "Falar bateria" → deve ouvir "Bateria em 85 por cento"
4. Ative "Transparência" → som ambiente ao fundo
5. Toque em alto-falante → alarme 2200 Hz
6. Ative leitor de notificações → receber mensagens em voz

## Problemas comuns

| Problema | Solução |
|----------|---------|
| APK não instala | Ativar "Fontes desconhecidas" em Configurações → Segurança |
| Nenhuma notificação | No app, habilitar `NotificationListenerService` nas permissões |
| Som ambiente não funciona | Garantir permissão de microfone e áudio |
| Bluetooth não detecta | Reiniciar Bluetooth do celular

⚠️ **Importante**: O app requer Bluetooth 4.0+ e Android 9.0+ (API 28)