# OBS WebSocket v5 simulado (puerto 4455) y un mando para las pruebas (4456):  obs_falso.py <dirección>
import asyncio,base64,hashlib,json,struct,sys
ADDR=sys.argv[1]
S={"mute":False,"rec":False,"scene":"Otra"}; N=0; K=0; slow=False; hung=False; off=False; subs=set(); PW="secreta"; SALT="sal"; CH="reto"; conns=set(); srv=None
def b64(x): return base64.b64encode(hashlib.sha256(x.encode()).digest()).decode()
AUTH=b64(b64(PW+SALT)+CH)
async def send(w,o):
    d=json.dumps(o).encode(); h=bytes([0x81])+(bytes([len(d)]) if len(d)<126 else bytes([126])+struct.pack(">H",len(d)) if len(d)<65536 else bytes([127])+struct.pack(">Q",len(d))); w.write(h+d); await w.drain()
async def recv(r):
    h=await r.readexactly(2); n=h[1]&127
    if n==126: n=struct.unpack(">H",await r.readexactly(2))[0]
    elif n==127: n=struct.unpack(">Q",await r.readexactly(8))[0]
    m=await r.readexactly(4); d=bytearray(await r.readexactly(n))
    for i in range(n): d[i]^=m[i%4]
    return h[0]&15,bytes(d)
async def event(t,cat,data):
    for w,mask in list(subs):
        if mask&cat:
            try: await send(w,{"op":5,"d":{"eventType":t,"eventIntent":cat,"eventData":data}})
            except Exception: subs.discard((w,mask))
async def client(r,w):
    global N,K,slow
    if off: w.close(); return # entró justo al cerrarse
    conns.add(w); me=None; K+=1
    while hung: await asyncio.sleep(.05)
    try:
        h=await r.readuntil(b"\r\n\r\n"); k=[l.split(b": ")[1] for l in h.split(b"\r\n") if l.lower().startswith(b"sec-websocket-key")][0]
        a=base64.b64encode(hashlib.sha1(k+b"258EAFA5-E914-47DA-95CA-C5AB0DC85B11").digest()); w.write(b"HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: "+a+b"\r\n\r\n")
        await send(w,{"op":0,"d":{"rpcVersion":1,"authentication":{"challenge":CH,"salt":SALT}}})
        while True:
            op,d=await recv(r)
            if op==8: return
            if op!=1: continue
            m=json.loads(d); x=m["d"]
            if m["op"]==1:
                if x.get("authentication")!=AUTH: w.write(bytes([0x88,2])+struct.pack(">H",4009)); await w.drain(); return
                if x.get("eventSubscriptions",0): me=(w,x["eventSubscriptions"]); subs.add(me)
                await send(w,{"op":2,"d":{"negotiatedRpcVersion":1}}); continue
            N+=1; q=x["requestType"]; a=x.get("requestData") or {}; ok=True; out={}
            if q=="ToggleInputMute": S["mute"]=not S["mute"]; out={"inputMuted":S["mute"]}
            elif q=="SetInputMute": S["mute"]=a["inputMuted"]
            elif q=="GetInputMute": out={"inputMuted":S["mute"]}
            elif q=="GetRecordStatus": out={"outputActive":S["rec"],"outputDuration":0}
            elif q=="ToggleRecord": S["rec"]=not S["rec"]
            elif q=="GetCurrentProgramScene": out={"currentProgramSceneName":S["scene"]}
            elif q=="GetStats": out={"activeFps":60.0,"cpuUsage":3.0,"renderSkippedFrames":0,"outputSkippedFrames":0,"renderTotalFrames":10,"outputTotalFrames":0}
            elif q in("GetVersion","GetStreamStatus"): out={"outputActive":False}
            else: ok=False
            if slow and q.startswith("Toggle"): slow=False; await asyncio.sleep(3.6)
            if hung: continue
            await send(w,{"op":7,"d":{"requestType":q,"requestId":x["requestId"],"requestStatus":{"result":ok,"code":100 if ok else 600,"comment":"no"},"responseData":out}})
            if q=="ToggleInputMute": await event("InputMuteStateChanged",8,{"inputName":"Mic","inputMuted":S["mute"]})
    except Exception: pass
    finally:
        conns.discard(w); subs.discard(me)
        try: w.close()
        except Exception: pass
async def ctl(r,w):
    global srv,slow,hung,off
    while True:
        l=(await r.readline()).decode().strip()
        if not l: return
        if l=="escena": S["scene"]="Juego" if S["scene"]!="Juego" else "Otra"; await event("CurrentProgramSceneChanged",4,{"sceneName":S["scene"]})
        elif l=="cuenta": w.write(f"{N}\n".encode())
        elif l=="conexiones": w.write(f"{K}\n".encode())
        elif l=="grabando": w.write(f"{S['rec']}\n".encode())
        elif l=="silenciado": w.write(f"{S['mute']}\n".encode())
        elif l=="lento": slow=True; w.write(b"ok\n") # lo siguiente que cambie algo se hace, pero tarda en contestar
        elif l=="callado": hung=not hung; w.write(b"ok\n") # hace lo que le piden, pero no contesta a nadie
        elif l=="cortar":
            off=True; srv.close()
            for c in list(conns): c.close()
        elif l=="abrir": off=False; srv=await asyncio.start_server(client,ADDR,4455)
async def main():
    global srv
    srv=await asyncio.start_server(client,ADDR,4455); await asyncio.start_server(ctl,ADDR,4456); await asyncio.Event().wait()
asyncio.run(main())
