# Legend AI 0.5 (player, legendas e transcrição local; sem tradução)
Não compilado nem testado.

## Gerar o APK
- GitHub: crie um repositório privado, envie o conteúdo desta pasta (confira se `.github/workflows/apk.yml` foi junto),
  abra Actions > APK e baixe o artefato LegendAI-apk. Só o código é enviado.
- Android Studio: abra a pasta, use Gradle 8.9 e JDK 17, depois Build > Build APK.

## Instalar
Descompacte, toque no app-debug.apk no celular e autorize a instalação de fonte desconhecida.

## Usar
Selecionar vídeo > Abrir legenda SRT ou VTT. O app não pede permissão de internet.
Os formatos aceitos dependem dos codecs do Media3 e do aparelho; alguns AVI e MOV podem falhar.

## Modelos de IA
Baixe no navegador e depois use "Importar modelo Whisper" no app (ficam em files/models/whisper):
- Recomendado: ggml-base-q5_1.bin, cerca de 60 MB
- Mais rápido, menos preciso: ggml-tiny-q5_1.bin, cerca de 32 MB
- https://huggingface.co/ggerganov/whisper.cpp/tree/main
Mantenha o app aberto durante a transcrição. Desinstalar o app apaga o modelo importado.

## Aquecimento
Em aquecimento severo, o app pausa antes de cada bloco e antes de cada janela de até 30 s do Whisper.
Uma janela já em processamento termina antes da pausa. Não testado no aparelho.
