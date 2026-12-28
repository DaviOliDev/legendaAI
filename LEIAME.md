# LegendAI6
Não compilado no ambiente de desenvolvimento e não testado em celular ou Windows.

## APK
Envie esta pasta (com .github) ao GitHub > Actions > APK > baixe LegendAI6-apk. Se não atualizar, desinstale o anterior.

## Modo celular (offline)
Importe ggml-tiny-q5_1.bin e/ou ggml-base-q5_1.bin de https://huggingface.co/ggerganov/whisper.cpp/tree/main
Em cada modelo, use "Testar velocidade neste vídeo" (vídeo com fala no 1º minuto). Deixe o celular esfriar entre os testes.

## Modo PC (Windows)
1. Instale Python 3.11 ou 3.12 (python.org).
2. Abra servidor/iniciar.bat. A primeira vez baixa bibliotecas e o modelo "small" (precisa de internet).
3. Permita o acesso no firewall apenas em rede privada.
4. No app: menu > "Celular ou PC" > "No PC", digite o IPv4 mostrado e a CHAVE, abra um vídeo e use "Transcrever falas".
PC e celular precisam estar na mesma rede. O áudio e a chave vão por HTTP sem criptografia: use só na sua rede de casa.
Teste: transcreva um vídeo de 1 minuto; a janela do servidor deve mostrar "POST /transcribe ... 200".

Interface 6: toque no vídeo para mostrar os controles; as demais funções ficam no menu.
