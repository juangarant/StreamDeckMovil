# Misma tabla de caracteres que HidOut.spanish() del móvil -> JSON [caracter, [[mods, usage]...]] para comprobarla en cada sistema.
import json,sys
S,A,AG=2,4,0x40
def tabla(mac):
    ag=A if mac else AG; m={}
    K={chr(97+i):4+i for i in range(26)}; K.update({str(i):0x1E+i-1 for i in range(1,10)}); K['0']=0x27
    for n,c in K.items():
        m[n]=[[0,c]]
        if n.isalpha(): m[n.upper()]=[[S,c]]
    m[' ']=[[0,0x2C]]
    m['ñ']=[[0,0x33]]; m['Ñ']=[[S,0x33]]; m['ç']=[[0,0x31]]; m['Ç']=[[S,0x31]]
    for i,c in enumerate('!"·$%&/()='): m[c]=[[S,0x27 if i==9 else 0x1E+i]]
    simple={"'":(0,0x2D),"?":(S,0x2D),"¡":(0,0x2E),"¿":(S,0x2E),"+":(0,0x30),"*":(S,0x30),",":(0,0x36),";":(S,0x36),".":(0,0x37),":":(S,0x37),"-":(0,0x38),"_":(S,0x38),"<":(0,0x64),">":(S,0x64),"º":(0,0x35),"ª":(S,0x35),"\\":(ag,0x35),"|":(ag,0x1E),"@":(ag,0x1F),"#":(ag,0x20),"€":(ag,0x08),"¬":(ag,0x23),"[":(ag,0x2F),"]":(ag,0x30),"{":(ag,0x34),"}":(ag,0x31),"~":(ag,0x33) if mac else (ag,0x21)}
    for c,k in simple.items(): m[c]=[list(k)]
    for (d,vs) in [((0,0x34),"áéíóú"),((0,0x2F),"àèìòù"),((S,0x34),"äëïöü"),((S,0x2F),"âêîôû")]:
        for i,v in enumerate(vs):
            b=K["aeiou"[i]]; m[v]=[list(d),[0,b]]; m[v.upper()]=[list(d),[S,b]]
    m["´"]=[[0,0x34],[0,0x2C]]; m["`"]=[[0,0x2F],[0,0x2C]]; m["^"]=[[S,0x2F],[0,0x2C]]; m["¨"]=[[S,0x34],[0,0x2C]]
    return [[c,s] for c,s in m.items()]
json.dump(tabla(sys.argv[1]=='mac'),open(sys.argv[2],'w'))
