# ---- world map: a normal form whose title starts with "bmap:" gets this layout instead of the usual one
import numpy as np
CELL,COLS,ROWS=32,13,7; MW,MH=CELL*COLS,CELL*ROWS
PAGES=[0xE3,0xE4,0xE5,0xE6,0xE8,0xE9,0xEA,0xEB,0xEC,0xED,0xEE,0xEF,0xF0,0xF1,0xF2,0xF3]
PAL=np.fromfile(R+'res/bedrockmap/palette.bin','uint8').reshape(-1,3)
for n,pg in enumerate(PAGES):
    q=Image.new('RGBA',(256,256),(0,0,0,0)); qd=ImageDraw.Draw(q)
    for i in range(256): x,y=i%16*16,i//16*16; qd.rectangle((x,y+3,x+8,y+13),fill=tuple(int(v) for v in PAL[n*256+i])+(255,))
    q.save(P+f'font/glyph_{pg:02X}.png')
ICON={"plus":["...11...","...11...","...11...","11111111","11111111","...11...","...11...","...11..."],
"minus":["........","........","........","11111111","11111111","........","........","........"],
"me":["..1111..",".1....1.","1..11..1","1.1111.1","1.1111.1","1..11..1",".1....1.","..1111.."],
"star":["...11...","...11...","11111111",".111111.","..1111..",".111111.",".11..11.","11....11"],
"face":["11111111","1......1","1.1..1.1","1......1","1..11..1","1.1111.1","1.1..1.1","11111111"],
"close":["11....11","111..111",".111111.","..1111..","..1111..",".111111.","111..111","11....11"]}
COL={"star":(255,205,60,255),"close":(255,90,80,255),"face":(110,220,100,255),"me":(255,120,70,255)}
TOOLS=[("minus","Zoom out",68,"left_bumper","button.menu_tab_left"),("plus","Zoom in",62,"right_bumper","button.menu_tab_right"),
 ("me","Find me",62,"y_14","button.controller_secondary_select"),("star","Waypoints",73,"x_14","button.controller_select"),("face","Faces",73,None,None),("close","Close",52,"b_14",None)]
TH=18
for n,_,wide,_,_ in TOOLS:
    im=Image.new('RGBA',(10,10),(0,0,0,0)); d2=ImageDraw.Draw(im)
    for y,r in enumerate(ICON[n]):
        for x,c in enumerate(r):
            if c=='1': d2.point((1+x,1+y),fill=COL.get(n,(240,240,240,255)))
    im.save(P+f'textures/minimap/tool_{n}.png')
    for state,fill,edge in (("",(22,22,26,235),(104,104,112,255)),("_on",(70,72,82,250),(255,255,255,255)),("_down",(40,42,50,250),(255,255,255,255))):
        im=Image.new('RGBA',(wide,TH),(0,0,0,255)); ImageDraw.Draw(im).rectangle((1,1,wide-2,TH-2),fill=fill,outline=edge); im.save(P+f'textures/minimap/bar_{n}{state}.png')
im=Image.new('RGBA',(CELL,CELL),(255,255,255,40)); ImageDraw.Draw(im).rectangle((0,0,CELL-1,CELL-1),outline=(0,0,0,255)); ImageDraw.Draw(im).rectangle((1,1,CELL-2,CELL-2),outline=(255,255,255,255)); im.save(P+'textures/minimap/cell_on.png')
im=Image.new('RGBA',(CELL,CELL),(255,255,255,100)); ImageDraw.Draw(im).rectangle((1,1,CELL-2,CELL-2),outline=(255,255,255,255)); im.save(P+'textures/minimap/cell_down.png')
NIGHT=PAL[((PAL.astype(int)-[14,14,14])**2*[4,7,3]).sum(1).argmin()]; Image.new('RGBA',(4,4),tuple(int(v) for v in NIGHT)+(255,)).save(P+'textures/minimap/night.png')
# Arrows on the edges, for finding out that the map can be moved. They are only pictures: the piece of map under one is the button
for n,turn in (('north',0),('west',90),('south',180),('east',270)):
    q=8; im=Image.new('RGBA',(14*q,14*q),(0,0,0,0)); d2=ImageDraw.Draw(im); d2.polygon([(7*q,1*q),(13*q,12*q),(1*q,12*q)],fill=(20,20,24,255)); d2.polygon([(7*q,int(3.6*q)),(int(10.9*q),int(10.7*q)),(int(3.1*q),int(10.7*q))],fill=(255,255,255,255))
    im.rotate(turn).resize((56,56),Image.LANCZOS).save(P+f'textures/minimap/go_{n}.png')
Image.new('RGBA',(4,4),(12,12,16,190)).save(P+'textures/minimap/strip.png')
def title(expr): return [{"binding_name":"#title_text"},{"binding_type":"view","source_property_name":expr,"target_property_name":"#visible"}]
HAS="(not ((#title_text - 'bmap:') = #title_text))"; NOT="((#title_text - 'bmap:') = #title_text)"
tl={"anchor_from":"top_left","anchor_to":"top_left"}
def pic(scale,layer,**k): return {"type":"label","localize":False,"shadow":False,"color":[1,1,1],"font_scale_factor":scale,"text_alignment":"left","layer":layer,**tl,"offset":[round(-scale,2),round(-4*scale,2)],**k}
def pict(name,size,**k): return {"type":"image","texture":"textures/minimap/"+name,"size":size,**k}
form=[{"binding_type":"collection_details","binding_collection_name":"form_buttons"}]
col=lambda n,t:{"binding_name":n,"binding_name_override":t,"binding_type":"collection","binding_collection_name":"form_buttons"}
CLICK="button.form_button_click"
def press(extra=None):
    m=[{"from_button_id":"button.menu_select","to_button_id":CLICK,"mapping_type":"pressed"},{"from_button_id":"button.menu_ok","to_button_id":CLICK,"mapping_type":"focused"}]
    return m+([{"from_button_id":extra,"to_button_id":CLICK,"mapping_type":"global"}] if extra else [])
# Where the controller goes from the bottom row of the map to the bar and back
gap=3; total=sum(t[2] for t in TOOLS)+gap*(len(TOOLS)-1); mids=[]; at=-total/2
for t in TOOLS: mids.append(at+t[2]/2); at+=t[2]+gap
cellmid=[(c-COLS/2+.5)*CELL for c in range(COLS)]
near=lambda v,l: min(range(len(l)),key=lambda i:abs(l[i]-v))
cells=[]
for i in range(COLS*ROWS):
    c,r=i%COLS,i//COLS; o={"collection_index":i,"offset":[c*CELL,r*CELL],"$id":f"map_{c}_{r}"}
    if r==ROWS-1: o["$down"]="tool_"+TOOLS[near(cellmid[c],mids)][0]
    if (c,r)==(COLS//2,ROWS//2): o["$first"]=10   # a controller starts in the middle
    cells.append({f"c{i}@server_form.bedrock_map_cell":o})
land=lambda kind:[{f"p{i}@server_form.bedrock_map_{kind}":{"collection_index":i,"offset":[i%COLS*CELL,i//COLS*CELL]}} for i in range(COLS*ROWS)]
LIGHT="(not ((#title_text - 'light:') = #title_text))"; SHARP="((#title_text - 'light:') = #title_text)"
def lands(kind,expr): return {kind:{"type":"collection_panel","size":[MW,MH],"layer":2,**tl,"collection_name":"form_buttons","bindings":title(expr),"controls":land(kind)}}
# The same piece half a tile to the left lies under each, so the hairline gaps between tiles show the neighbour's colour
def piece(s): return {"type":"panel","size":[CELL,CELL],**tl,"controls":[{"under":{**pic(s,1,text="#piece",bindings=[col("#form_button_text","#piece")]),"offset":[round(-6*s,2),round(-4*s,2)]}},{"land":pic(s,2,text="#piece",bindings=[col("#form_button_text","#piece")])}]}
bar=[]
for k,(n,words,wide,hint,key) in enumerate(TOOLS):
    if k: bar.append({f"gap{k}":{"type":"panel","size":[gap,TH]}})
    bar.append({f"{n}@common.button":{"collection_index":COLS*ROWS+k,"size":[wide,TH],"$focus_id":"tool_"+n,"$focus_override_up":f"map_{near(mids[k],cellmid)}_{ROWS-1}",
      "button_mappings":press(key),"bindings":form,"controls":[
      {"default":pict("bar_"+n,[wide,TH])},{"hover":pict(f"bar_{n}_on",[wide,TH])},{"pressed":pict(f"bar_{n}_down",[wide,TH])},
      {"icon":{"type":"panel","size":[10,10],"layer":3,"anchor_from":"left_middle","anchor_to":"left_middle","offset":[5,0],"controls":[{"image":pict("tool_"+n,[10,10])}],
        **({"bindings":[{"binding_name":"(not #gamepad_helper_visible)","binding_name_override":"#visible"}]} if hint else {})}},
      *([{f"hint@common.gamepad_helper_{hint}":{"anchor_from":"left_middle","anchor_to":"left_middle","offset":[2,0],"layer":3,"$gamepad_helper_layer":3,"$hide_description":True,
        "$gamepad_helper_size":[16,16],"$gamepad_helper_icon_size":[16,16]}}] if hint else []),
      {"words":{"type":"label","text":"#words" if n=="face" else words,"localize":False,"shadow":True,"color":[1,1,1],"layer":3,"anchor_from":"left_middle","anchor_to":"left_middle","offset":[19,0],
        **({"bindings":[col("#form_button_text","#words")]} if n=="face" else {})}}]}})
w('ui/server_form.json',{"namespace":"server_form",
 "main_screen_content":{"size":["100%","100%"]},
 "main_screen_content/server_form_factory":{"size":["100%","100%"],"control_ids":{"long_form":"@server_form.bedrock_map_or_form","custom_form":"@server_form.custom_form"}},
 "bedrock_map_or_form":{"type":"panel","size":["100%","100%"],"controls":[
  {"usual_form@server_form.long_form":{"bindings":title(NOT)}},{"bedrock_map@server_form.bedrock_map":{"bindings":title(HAS)}}]},
 "bedrock_map":{"type":"panel","size":["100%","100%"],"layer":2,"controls":[
  {"night":pict("night",[2000,2000],layer=0)},
  {"land":{"type":"panel","size":[MW,MH],"anchor_from":"center","anchor_to":"center","controls":[
    lands("sharp",SHARP),lands("light",LIGHT),
    {"cells":{"type":"collection_panel","size":[MW,MH],"layer":2,**tl,"collection_name":"form_buttons","controls":cells}},
    *[{"go_"+n:pict("go_"+n,[14,14],layer=20,anchor_from=a,anchor_to=a,offset=o)} for n,a,o in (("north","top_middle",[0,20]),("south","bottom_middle",[0,-16]),("west","left_middle",[5,0]),("east","right_middle",[-5,0]))]]}},
  {"strip":pict("strip",[250,24],layer=28,anchor_from="top_middle",anchor_to="top_middle",offset=[0,1])},
  {"hint":{"type":"label","text":"Press a spot on the map to move there","localize":False,"shadow":True,"color":[.78,.78,.82],"layer":30,"anchor_from":"top_middle","anchor_to":"top_middle","offset":[0,14]}},
  {"heading":{"type":"label","text":"#heading","localize":False,"shadow":True,"color":[1,1,1],"layer":30,"anchor_from":"top_middle","anchor_to":"top_middle","offset":[0,3],"bindings":[{"binding_name":"#title_text"},
    {"binding_type":"view","source_property_name":"(#title_text - 'bmap:')","target_property_name":"#marked"},
    {"binding_type":"view","source_property_name":"(#marked - 'light:')","target_property_name":"#heading"}]}},
  {"bar":{"type":"stack_panel","orientation":"horizontal","size":[total,TH],"layer":30,"anchor_from":"bottom_middle","anchor_to":"bottom_middle","offset":[0,-1],"collection_name":"form_buttons","controls":bar}}]},
 "bedrock_map_sharp":piece(0.1),"bedrock_map_light":piece(0.2),
 "bedrock_map_cell":{"type":"panel","size":[CELL,CELL],**tl,"$id|default":"","$down|default":"","$first|default":0,"controls":[
  {"click@common.button":{"size":[CELL,CELL],"layer":10,"$focus_id":"$id","$focus_override_down":"$down","$button_focus_precedence":"$first","button_mappings":press(),"controls":[
    {"default":{"type":"panel","size":[CELL,CELL]}},{"hover":pict("cell_on",[CELL,CELL])},{"pressed":pict("cell_down",[CELL,CELL])}],"bindings":form}}]}})
print('screen',MW,MH,'bar',total)
