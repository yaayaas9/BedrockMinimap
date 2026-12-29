import json,os,zipfile
from PIL import Image,ImageDraw
R='/home/claude/mm/'; P=R+'pack/'; N=61; S=0.1; T=1; B=2   # tile = 10 text units * 0.1 = 1 GUI pixel
for d in('ui/minimap','textures/minimap','font'): os.makedirs(P+d,exist_ok=True)
def w(p,o): open(P+p,'w').write(json.dumps(o,indent=1))
V=[0,16,1]
w('manifest.json',{"format_version":2,"header":{"name":"Bedrock Minimap","description":"Made by Yousef. A minimap and a world map for Geyser servers. Needs the matching server mod.","uuid":"e2d7b9a4-0f0b-4a56-8f0e-6b9b1c3d5a71","version":V,"min_engine_version":[1,21,0]},
 "modules":[{"type":"resources","uuid":"51f6f7a0-9d6e-4a7b-b1a4-0c8f2de97e13","version":V}]})
f=Image.new('RGBA',(16,16),(0,0,0,0)); fd=ImageDraw.Draw(f); fd.rectangle((0,0,15,15),outline=(30,30,34,255)); fd.rectangle((1,1,14,14),outline=(150,150,156,255)); f.save(P+'textures/minimap/frame.png')
Image.new('RGBA',(4,4),(16,16,20,255)).save(P+'textures/minimap/background.png')
w('textures/minimap/frame.json',{"nineslice_size":2,"base_size":[16,16]})
q=8; ring=Image.new('RGBA',(65*q,65*q),(0,0,0,0)); rd=ImageDraw.Draw(ring); disc=Image.new('RGBA',(65*q,65*q),(0,0,0,0)); ImageDraw.Draw(disc).ellipse((q,q,64*q-1,64*q-1),fill=(16,16,20,255))
rd.ellipse((0,0,65*q-1,65*q-1),fill=(30,30,34,255)); rd.ellipse((q,q,64*q-1,64*q-1),fill=(150,150,156,255)); rd.ellipse((int(2.2*q),int(2.2*q),int(62.8*q)-1,int(62.8*q)-1),fill=(0,0,0,0))
for n,i in (('ring',ring),('disc',disc)): i.resize((260,260),Image.LANCZOS).save(P+f'textures/minimap/{n}.png')
K=8; big=Image.new('RGBA',(36*K,36*K),(0,0,0,0)); bd=ImageDraw.Draw(big)
pts=lambda s:[(18*K,(18-14*s)*K),((18+10*s)*K,(18+11*s)*K),(18*K,(18+5*s)*K),((18-10*s)*K,(18+11*s)*K)]
bd.polygon(pts(1.18),fill=(20,20,20,255)); bd.polygon(pts(.86),fill=(235,50,45,255))
for i in range(32): big.rotate(-11.25*i,Image.BICUBIC).resize((36,36),Image.LANCZOS).save(P+f'textures/minimap/arrow_{i:02d}.png')
def v(expr,target,src=True):
    b={"binding_type":"view","source_property_name":expr,"target_property_name":target}
    if src: b.update({"source_control_name":"minimap_data","resolve_sibling_scope":True})
    return b
ON=v("(not ((#preserved_text - 'xm1') = #preserved_text))","#visible"); W=N*T+2*B
has=lambda t: v(f"(not ((#preserved_text - 'x{t}') = #preserved_text))","#visible")
# The sharp picture has tiles of half a GUI pixel, the light one of a whole one. The characters are the world map's.
# Each has its own messages, so the one that is off costs nothing. Under the light one lies the same picture half a tile
# further, which hides the hairline gaps between tiles. The sharp one's gaps are too thin to show, and it has enough tiles
def pic_from(src,expr,target): return {"binding_type":"view","source_control_name":src,"resolve_sibling_scope":True,"source_property_name":expr,"target_property_name":target}
def tiles(token,src,key,S,dx,layer): return {"type":"label","text":"#map","localize":False,"shadow":False,"color":[1,1,1],"font_scale_factor":S,"text_alignment":"center","layer":layer,"$update_string":f"geyseropt:{key}:",
  "anchor_from":"top_left","anchor_to":"top_left","offset":[round(B+dx-S,3),round(B-4*S,3)],"bindings":[pic_from(src,"(#preserved_text - $update_string)","#map"),has(token)]}
def letter(t,a,o): return {"type":"label","text":t,"localize":False,"shadow":True,"color":[1,1,1],"font_scale_factor":0.5,"layer":9,"anchor_from":a,"anchor_to":a,"offset":o}
def keeper_for(key): return {"type":"panel","size":[0,0],"$update_string":f"geyseropt:{key}:","bindings":[{"binding_name":"#tip_text","binding_condition":"always"},
  {"binding_name":"#tip_text","binding_name_override":"#preserved_text","binding_condition":"visibility_changed"},v("(not (#tip_text = #preserved_text) and not ((#tip_text - $update_string) = #tip_text))","#visible",False)]}
def flat(name,size,off,layer): return {"type":"image","texture":"textures/minimap/"+name,"size":size,"anchor_from":"top_left","anchor_to":"top_left","offset":off,"layer":layer}
def pair(token,under,size,off,over): return {"type":"panel","size":[W,W],"anchor_from":"top_left","anchor_to":"top_left","bindings":[has(token)],"controls":[{"under":flat(under,size,off,1)},{"over":flat(over,[W,W],[0,0],6)}]}
sq=[{"minimap_data":{"type":"panel","size":[0,0],"bindings":[
  {"binding_name":"#tip_text","binding_condition":"always"},{"binding_name":"#tip_text","binding_name_override":"#preserved_text","binding_condition":"visibility_changed"},
  v("(not (#tip_text = #preserved_text) and not ((#tip_text - $update_string) = #tip_text))","#visible",False)]}},
 {"square":pair("sQ","background",[N*T,N*T],[B,B],"frame")},{"circle":pair("sC","disc",[W,W],[0,0],"ring")},
 {"sharp_data":keeper_for("maph")},{"middle_data":keeper_for("mapm")},{"light_data":keeper_for("mapl")},{"tiny_data":keeper_for("mapt")},{"backup_data":keeper_for("mapb")},
 # When the game loses a picture, this simple one shows instead of black
 {"backup":tiles("m1","backup_data","mapb",round(6.1/31,4),0,2)},
 {"sharp":tiles("qH","sharp_data","maph",0.05,0,5)},
 # 82 tiles of three quarters of a GUI pixel, the last half of one is under the frame. Where a GUI pixel is 4 or 8 real ones
 # a tile is 3 or 6, so with this small shift no gap between two tiles is ever where a real pixel gets its colour
 {"middle":tiles("qM","middle_data","mapm",0.075,0.0375,5)},{"light_under":tiles("qL","light_data","mapl",0.1,0.5,4)},{"light":tiles("qL","light_data","mapl",0.1,0,5)},
 {"tiny_under":tiles("qT","tiny_data","mapt",round(6.1/31,4),0.9,4)},{"tiny":tiles("qT","tiny_data","mapt",round(6.1/31,4),0,5)}]
for i in range(32):
    sq.append({f"arrow_{i:02d}":{"type":"image","texture":f"textures/minimap/arrow_{i:02d}","size":[7,7],"layer":8,"anchor_from":"top_left","anchor_to":"top_left","offset":[W/2-3.5,W/2-3.5],
      "bindings":[v(f"(not ((#preserved_text - 'xm1d{i:02d}') = #preserved_text))","#visible")]}})
sq+=[{"letters":{"type":"panel","size":[W,W],"anchor_from":"top_left","anchor_to":"top_left","bindings":[ON],"controls":[{"north":letter("N","top_middle",[0,1])},{"south":letter("S","top_middle",[0,W-6])},{"west":letter("W","top_left",[3,W/2-3])},{"east":letter("E","top_right",[-3,W/2-3])}]}}]
keep={**sq[0]["minimap_data"],"$update_string":"geyseropt:cooldown:"}
def when(t,size): return {"type":"panel","size":size,"bindings":[v(f"(not ((#preserved_text - 'x{t}') = #preserved_text))","#visible")]}
w('ui/minimap/ui.json',{"namespace":"minimap",
 # On the right side an empty space pushes the map over
 "place":{"type":"stack_panel","orientation":"horizontal","size":["100% - 6px",W],"controls":[{"minimap_data":keep},{"push":when('mR',[f"100% - {W}px",1])},{"map@minimap.minimap":{}}]},
 "keeper":keep,"space":when('mL',["100%",W+3]),"minimap":{"type":"panel","size":[W,W],"$update_string":"geyseropt:cooldown:","controls":sq}})
exec(open(R+'worldmap_ui.py').read())
w('ui/_ui_defs.json',{"ui_defs":["ui/minimap/ui.json"]})
w('ui/hud_screen.json',{"namespace":"hud",
 "root_panel/mob_effects_renderer":{"ignored":True},
 "root_panel":{"modifications":[{"array_name":"controls","operation":"insert_back","value":[{"bedrock_minimap@minimap.place":{"anchor_from":"top_left","anchor_to":"top_left","offset":[3,3],"layer":1}}]}]},
 # On the left side the game's own Position line and chat move down under it
 "root_panel/chat_stack":{"modifications":[{"array_name":"controls","operation":"insert_front","value":[{"minimap_data@minimap.keeper":{}},{"minimap_space@minimap.space":{}}]}]}})
os.path.exists(R+'icon.png') and Image.open(R+'icon.png').save(P+'pack_icon.png')
z=zipfile.ZipFile(R+'dist/Bedrock_Minimap.mcpack','w',zipfile.ZIP_DEFLATED)
for a,_,fs in os.walk(P):
    for n in sorted(fs): z.write(os.path.join(a,n),os.path.relpath(os.path.join(a,n),P))
z.close(); print('frame',W)
