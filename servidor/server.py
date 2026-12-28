import os, secrets
import numpy as np
from fastapi import FastAPI, Header, HTTPException, Request
from fastapi.responses import PlainTextResponse
from faster_whisper import WhisperModel

KEY = os.getenv("LEGEND_KEY") or secrets.token_hex(4)
model = WhisperModel(os.getenv("WHISPER_MODEL", "small"), device=os.getenv("WHISPER_DEVICE", "cpu"), compute_type="int8")
app = FastAPI()
print("\n  CHAVE PARA O CELULAR:", KEY, "\n", flush=True)

@app.post("/transcribe", response_class=PlainTextResponse)
async def transcribe(request: Request, lang: str = "auto", x_key: str = Header("")):
    if not secrets.compare_digest(x_key.encode(), KEY.encode()):
        raise HTTPException(401, "chave incorreta")
    body = bytearray()
    async for part in request.stream():
        body += part
        if len(body) > 4_000_000:
            raise HTTPException(413, "bloco grande demais")
    if len(body) % 2:
        raise HTTPException(400, "audio invalido")
    audio = np.frombuffer(bytes(body), "<i2").astype(np.float32) / 32768
    segments, info = model.transcribe(audio, language=None if lang == "auto" else lang, vad_filter=True, beam_size=1)
    rows = [f"{int(s.start * 1000)}\t{int(s.end * 1000)}\t{' '.join(s.text.split())}" for s in segments]
    return "\n".join([info.language] + rows)
