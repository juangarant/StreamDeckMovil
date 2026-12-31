# OBS WebSocket v5 simulado (puerto 4455) y un mando para las pruebas (4456):  obs_falso.py <dirección>
import asyncio,base64,hashlib,json,struct,sys,time
ADDR=sys.argv[1]
S={"mute":False,"rec":False,"scene":"Otra","mute2":True,"vol":0.125,"textos":{"Rotulo":""},"live":False,"total":0,"perdidos":0,"kind":"","transicion":0,"fin":0,"tarda":False,"niega":False}
DIARIO=[] # lo que se le ha mandado hacer, en orden
# Escenas con sus elementos y fuentes de audio, para los programas que salen en el directo (Directo.kt).
X={"escenas":{"Otra":["Con chat","Pantalla"],"Juego":[],"Con chat":[],"Pausa":[]},"audios":{"Pantalla":{"kind":"screen_capture","set":{},"mute":False,"vol":1.0},"Cascos":{"kind":"sck_audio_capture","set":{"type":0},"mute":True,"vol":1.0}},"slot":None}
for s,l in X["escenas"].items(): X["escenas"][s]=[{"sourceName":n,"sceneItemEnabled":True,"sceneItemId":i+1} for i,n in enumerate(l)]
def mundo(q,a):
    E,A=X["escenas"],X["audios"]; n=a.get("inputName") or a.get("sourceName")
    it=lambda: next(i for i in E[a["sceneName"]] if i["sceneItemId"]==a["sceneItemId"])
    def pon(s,src): E[s].append({"sourceName":src,"sceneItemEnabled":True,"sceneItemId":max([i["sceneItemId"] for i in E[s]],default=0)+1}); return {"sceneItemId":E[s][-1]["sceneItemId"]}
    def quita(src):
        for s in E: E[s]=[i for i in E[s] if i["sourceName"]!=src]
    if q=="GetSceneList": return {"scenes":[{"sceneName":s} for s in E]}
    if q=="GetSceneItemList": return {"sceneItems":[{**i,"sourceType":"OBS_SOURCE_TYPE_SCENE" if i["sourceName"] in E else "OBS_SOURCE_TYPE_INPUT","isGroup":None,"inputKind":A.get(i["sourceName"],{}).get("kind")} for i in E[a["sceneName"]]]}
    if q=="CreateScene":
        if a["sceneName"] in E: return None
        E[a["sceneName"]]=[]; return {}
    if q=="RemoveScene": del E[a["sceneName"]]; quita(a["sceneName"]); return {}
    if q=="CreateSceneItem": return pon(a["sceneName"],n)
    if q=="GetSceneItemId":
        l=[i["sceneItemId"] for i in E.get(a["sceneName"],[]) if i["sourceName"]==n]; return {"sceneItemId":l[0]} if l else None
    if q=="SetSceneItemEnabled": it()["sceneItemEnabled"]=a["sceneItemEnabled"]; return {}
    if q in("SetSceneItemLocked",): it()["lock"]=True; return {}
    if q=="SetSceneItemIndex": e=E[a["sceneName"]]; i=it(); e.remove(i); e.insert(a["sceneItemIndex"],i); return {}
    if q=="GetPersistentData": return {"slotValue":X["slot"]}
    if q=="SetPersistentData": X["slot"]=a["slotValue"]; return {}
    if q=="CreateInput" and a["inputKind"] in("sck_audio_capture","ffmpeg_source"):
        if n in A: return None
        A[n]={"kind":a["inputKind"],"set":a["inputSettings"],"mute":False,"vol":1.0,"filtros":[]}; return pon(a["sceneName"],n)
    if n not in A: return None
    f=A[n]
    if q=="RemoveInput": del A[n]; quita(n); return {}
    if q=="SetInputName":
        if a["newInputName"] in A: return None
        A[a["newInputName"]]=A.pop(n)
        for s in E.values():
            for i in s:
                if i["sourceName"]==n: i["sourceName"]=a["newInputName"]
        return {}
    if q=="TriggerMediaInputAction": f["orden"]=a["mediaAction"]; return {}
    if q=="GetSourceFilterList": return {"filters":f["filtros"]}
    if q=="CreateSourceFilter": f["filtros"].append({"filterName":a["filterName"],"filterKind":a["filterKind"],"filterSettings":a["filterSettings"],"filterEnabled":True,"filterIndex":len(f["filtros"])}); return {}
    if q=="SetSourceFilterEnabled": next(x for x in f["filtros"] if x["filterName"]==a["filterName"])["filterEnabled"]=a["filterEnabled"]; return {}
    for g,s,k,c in (("GetInputSettings","SetInputSettings","inputSettings","set"),("GetInputMute","SetInputMute","inputMuted","mute"),("GetInputVolume","SetInputVolume","inputVolumeMul","vol"),("GetInputAudioTracks","SetInputAudioTracks","inputAudioTracks","pistas"),("GetInputAudioMonitorType","SetInputAudioMonitorType","monitorType","monitor"),("GetInputAudioSyncOffset","SetInputAudioSyncOffset","inputAudioSyncOffset","retraso")):
        if q==g: return {k:f.get(c)}
        if q==s: f[c]=a[k]; return {}
N=0; K=0; slow=False; hung=False; off=False; subs=set(); PW="secreta"; SALT="sal"; CH="reto"; conns=set(); srv=None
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
            N+=1; q=x["requestType"]; a=x.get("requestData") or {}; ok=True; out={}; code=600
            two=a.get("inputName")=="Mic 2" # otro micrófono, que empieza silenciado
            if q.startswith(("Set","Start","Stop","Toggle")) and "Settings" not in q and "PersistentData" not in q: DIARIO.append([round(time.time(),3),q,*[v for v in a.values()],*([time.time()>=S["fin"]] if q=="StartStream" else [])])
            w0=mundo(q,a)
            if w0 is not None: out=w0
            elif two and q=="GetInputMute": out={"inputMuted":S["mute2"]}
            elif two and q=="SetInputMute": S["mute2"]=a["inputMuted"]
            elif q=="ToggleInputMute": S["mute"]=not S["mute"]; out={"inputMuted":S["mute"]}
            elif q=="SetInputMute": S["mute"]=a["inputMuted"]
            elif q=="GetInputMute": out={"inputMuted":S["mute"]}
            elif q=="GetRecordStatus": out={"outputActive":S["rec"],"outputDuration":0}
            elif q=="ToggleRecord": S["rec"]=not S["rec"]
            elif q=="GetCurrentProgramScene": out={"currentProgramSceneName":S["scene"]}
            elif q=="GetStats": out={"activeFps":60.0,"cpuUsage":3.0,"renderSkippedFrames":0,"outputSkippedFrames":0,"renderTotalFrames":10,"outputTotalFrames":0}
            elif q=="GetVersion": pass
            elif q=="GetStreamStatus":
                if S["live"]: S["total"]+=60; S["perdidos"]+=6 if S["live"]=="mal" else 0
                out={"outputActive":bool(S["live"]),"outputDuration":1000,"outputSkippedFrames":S["perdidos"],"outputTotalFrames":S["total"],"outputBytes":S["total"]*12000}
            elif q=="GetInputVolume": out={"inputVolumeMul":S["vol"],"inputVolumeDb":0}
            elif q=="SetInputVolume": S["vol"]=a["inputVolumeMul"]
            elif q=="SetCurrentProgramScene" and a["sceneName"]=="Borrada": ok=False
            elif q=="SetCurrentProgramScene": S["scene"]=a["sceneName"]; S["fin"]=time.time()+S["transicion"]
            elif q=="GetCurrentSceneTransitionCursor": out={"transitionCursor":1.0 if time.time()>=S["fin"] else 0.4}
            elif q=="StartStream" and not S["live"]: S["live"]=False if S["niega"] else "si" # «niega»: dice que sí, pero no arranca (sin internet, con otra clave…)
            elif q=="StopStream" and S["live"]: S["live"]="si" if S["tarda"] else False # «tarda»: dice que sí, pero sigue emitiendo
            elif q in("StartStream","StopStream"): ok=False; code=500 if q=="StartStream" else 501
            elif q=="GetSpecialInputs": out={"desktop1":"Audio","desktop2":None,"mic1":"Mic","mic2":None,"mic3":None,"mic4":None}
            elif q=="GetInputList": out={"inputs":[{"inputName":"Mic","inputKind":"coreaudio_input_capture"},{"inputName":"Mic 2","inputKind":"coreaudio_input_capture"},{"inputName":"Audio","inputKind":"coreaudio_output_capture"}]+[{"inputName":n,"inputKind":"text_ft2_source_v2"} for n in S["textos"]]+[{"inputName":n,"inputKind":v["kind"]} for n,v in X["audios"].items()]}
            elif q=="GetInputKindList": out={"inputKinds":["image_source","text_ft2_source_v2"]}
            elif q=="CreateInput" and "text" in a["inputSettings"]: S["textos"][a["inputName"]]=a["inputSettings"]["text"]; S["kind"]=a["inputKind"]+"@"+a["sceneName"]
            elif q=="SetInputSettings" and a["inputName"] in S["textos"]: S["textos"][a["inputName"]]=a["inputSettings"]["text"]
            else: ok=False
            if slow and q.startswith("Toggle"): slow=False; await asyncio.sleep(3.6)
            if hung: continue
            state=lambda: event("StreamStateChanged",64,{"outputActive":bool(S["live"]),"outputState":"OBS_WEBSOCKET_OUTPUT_"+("STARTED" if S["live"] else "STOPPED")})
            changed=q in("StartStream","StopStream") and ok and not S["tarda"]
            if changed and S["niega"]: await state(); await asyncio.sleep(0.05) # el aviso llega antes que la respuesta
            await send(w,{"op":7,"d":{"requestType":q,"requestId":x["requestId"],"requestStatus":{"result":ok,"code":100 if ok else code,"comment":"no"},"responseData":out}})
            if q=="ToggleInputMute": await event("InputMuteStateChanged",8,{"inputName":"Mic","inputMuted":S["mute"]})
            if changed and not S["niega"]: await state()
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
        elif l.startswith("dime "): w.write((json.dumps(S[l[5:]],ensure_ascii=False)+"\n").encode())
        elif l=="diario": w.write((json.dumps(DIARIO,ensure_ascii=False)+"\n").encode()); DIARIO.clear()
        elif l=="mundo": w.write((json.dumps(X,ensure_ascii=False)+"\n").encode())
        elif l.startswith("pon "): exec(l[4:]); await event("SceneItemCreated",128,{}); w.write(b"ok\n") # cambia algo a mano, como quien usa OBS
        elif l.startswith("directo "): S["live"]={"no":False}.get(l[8:],l[8:]); w.write(b"ok\n")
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
