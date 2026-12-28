"""Layer-isolated Pillow renderer. Each object is drawn on its own transparent layer."""
from __future__ import annotations
import math, os, random, subprocess, tempfile
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont, ImageFilter
from .schema import VideoPlan, Scene

PALETTES = {
    "midnight": ((8,15,35),(17,47,76),(40,100,120),(255,211,125),(236,244,255)),
    "dawn": ((42,43,78),(126,91,120),(226,143,105),(255,210,133),(255,239,220)),
    "warm": ((54,31,36),(133,65,49),(210,125,70),(255,199,104),(255,239,210)),
    "cool": ((12,35,54),(26,89,111),(69,151,158),(171,225,230),(240,252,255)),
    "earth": ((38,40,35),(83,91,64),(145,126,82),(213,180,112),(245,233,201)),
}

def _font(size: int, bold: bool = False):
    candidates = ["/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf" if bold else "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
                  "/system/fonts/NotoNaskhArabic-Regular.ttf", "/system/fonts/Roboto-Regular.ttf"]
    for path in candidates:
        if os.path.exists(path):
            try: return ImageFont.truetype(path, size)
            except Exception: pass
    return ImageFont.load_default()

def _layer(size): return Image.new("RGBA", size, (0,0,0,0))

def _composite(base, layer):
    # Composite full-canvas layers; no object's local clipping mask can erase another object.
    base.alpha_composite(layer)

def _draw_sun(layer, cx, cy, radius, t, colors):
    d = ImageDraw.Draw(layer, "RGBA")
    # Many short tapered rays, not a few thick strokes.
    for i in range(36):
        a = 2*math.pi*i/36 + t*0.05
        r1, r2 = radius*1.22, radius*(1.42 + 0.04*math.sin(t*2+i))
        p1=(cx+math.cos(a)*r1, cy+math.sin(a)*r1)
        p2=(cx+math.cos(a+0.035)*r1, cy+math.sin(a+0.035)*r1)
        tip=(cx+math.cos(a+0.018)*r2, cy+math.sin(a+0.018)*r2)
        d.polygon([p1,p2,tip], fill=(*colors[3],175))
    glow=_layer(layer.size); gd=ImageDraw.Draw(glow)
    gd.ellipse((cx-radius*1.7,cy-radius*1.7,cx+radius*1.7,cy+radius*1.7), fill=(*colors[3],35))
    glow=glow.filter(ImageFilter.GaussianBlur(max(8,int(radius*.32))))
    layer.alpha_composite(glow)
    d=ImageDraw.Draw(layer,"RGBA")
    d.ellipse((cx-radius,cy-radius,cx+radius,cy+radius), fill=(*colors[3],255))
    d.ellipse((cx-radius*.72,cy-radius*.72,cx+radius*.72,cy+radius*.72), outline=(255,245,205,95), width=3)

def _draw_cloud(layer, x, y, scale, colors, drift=0):
    d=ImageDraw.Draw(layer,"RGBA"); x += drift
    # Cloud built from overlapping soft lobes and a shaped lower silhouette.
    d.ellipse((x,y+scale*.28,x+scale*.62,y+scale*.86), fill=(*colors[4],225))
    d.ellipse((x+scale*.28,y,x+scale*.95,y+scale*.85), fill=(*colors[4],240))
    d.ellipse((x+scale*.68,y+scale*.22,x+scale*1.28,y+scale*.86), fill=(*colors[4],225))
    d.rounded_rectangle((x+scale*.16,y+scale*.43,x+scale*1.12,y+scale*.88), radius=int(scale*.2), fill=(*colors[4],235))
    d.arc((x+scale*.22,y+scale*.48,x+scale*1.05,y+scale*.86), 0,180, fill=(255,255,255,80), width=max(1,int(scale*.025)))

def _draw_rain(layer, w, h, t, seed=4):
    d=ImageDraw.Draw(layer,"RGBA"); rng=random.Random(seed)
    for i in range(100):
        x=(rng.random()*w + t*(35+rng.random()*30))%w
        y=(rng.random()*h + t*(170+rng.random()*100))%h
        length=7+rng.random()*13
        d.line((x,y,x-3,y+length), fill=(160,220,245,100+rng.randrange(80)), width=1+rng.randrange(2))

def _draw_ocean(layer,w,h,top,colors,t):
    d=ImageDraw.Draw(layer,"RGBA")
    d.rectangle((0,top,w,h), fill=(*colors[1],255))
    # layered curved wave bands and tiny moving highlights
    for band in range(5):
        y0=top+band*(h-top)/5
        pts=[]
        for x in range(-20,w+30,12):
            y=y0+math.sin(x*.018+t*1.8+band)* (5+band*1.7)
            pts.append((x,y))
        d.line(pts, fill=(*colors[2],150-band*15), width=2+band%2)
    for i in range(90):
        x=(i*83+t*(20+i%4*8))%w; y=top+18+(i*37)%(max(1,h-top-28))
        ww=5+(i%9)*2
        d.line((x,y,x+ww,y+math.sin(t+i)*1.8), fill=(205,238,240,70+i%90), width=1)

def _draw_moon(layer,cx,cy,r,colors,t):
    glow=_layer(layer.size); gd=ImageDraw.Draw(glow)
    gd.ellipse((cx-r*1.9,cy-r*1.9,cx+r*1.9,cy+r*1.9), fill=(220,235,255,35))
    layer.alpha_composite(glow.filter(ImageFilter.GaussianBlur(max(8,int(r*.3)))))
    d=ImageDraw.Draw(layer,"RGBA")
    d.ellipse((cx-r,cy-r,cx+r,cy+r),fill=(244,240,218,255))
    d.ellipse((cx-r*.62,cy-r*.92,cx+r*1.1,cy+r*.9),fill=(*colors[0],255))
    # subtle crater details remain within the moon's own object layer
    for ox,oy,rr in [(-.2,-.3,.12),(.15,.18,.08),(-.34,.28,.06)]:
        x,y=cx+ox*r*2,cy+oy*r*2
        d.ellipse((x-rr*r,y-rr*r,x+rr*r,y+rr*r),outline=(190,194,190,90),width=2)

def _subtitle(img, text, w, h):
    if not text: return
    layer=_layer(img.size); d=ImageDraw.Draw(layer,"RGBA")
    font=_font(max(18,int(h*.034)),True)
    # keep subtitle in a dedicated lower band, never overpaint scene layers
    max_width=int(w*.86)
    words=text.split(); lines=[]; line=""
    for word in words:
        test=(line+" "+word).strip()
        if d.textbbox((0,0),test,font=font)[2] <= max_width: line=test
        else:
            if line: lines.append(line)
            line=word
    if line: lines.append(line)
    lines=lines[-2:]
    y=h-int(h*.095)-len(lines)*int(h*.045)
    for line in lines:
        box=d.textbbox((0,0),line,font=font,stroke_width=1); tw=box[2]-box[0]; th=box[3]-box[1]
        x=(w-tw)//2
        d.rounded_rectangle((x-18,y-8,x+tw+18,y+th+9),radius=12,fill=(4,8,18,155))
        d.text((x,y),line,font=font,fill=(255,255,255,255),stroke_width=1,stroke_fill=(0,0,0,160))
        y += int(h*.046)
    img.alpha_composite(layer)

def render_frame(scene: Scene, plan: VideoPlan, t: float, scene_index: int) -> Image.Image:
    w,h=plan.width,plan.height
    colors=PALETTES.get(scene.palette,PALETTES["midnight"])
    # Background gradient
    img=Image.new("RGBA",(w,h)); pix=img.load()
    for y in range(h):
        q=y/max(1,h-1); c=tuple(int(colors[0][i]*(1-q)+colors[1][i]*q) for i in range(3))
        for x in range(w): pix[x,y]=(*c,255)
    # Every drawable object owns a full-canvas transparent layer. Its mask never clips neighbors.
    objects={x.lower() for x in scene.objects}
    visual=(scene.visual+" "+" ".join(scene.objects)).lower()
    if any(k in visual for k in ["sun","خورشید","آفتاب"]): objects.add("sun")
    if any(k in visual for k in ["moon","ماه"]): objects.add("moon")
    if any(k in visual for k in ["ocean","sea","دریا","آب"]): objects.add("ocean")
    if any(k in visual for k in ["rain","باران"]): objects.add("rain")
    if any(k in visual for k in ["cloud","ابر"]): objects.add("cloud")
    if "cloud" in objects:
        layer=_layer((w,h)); _draw_cloud(layer,w*.12,h*.19,w*.19,colors,math.sin(t*.7)*w*.015); _draw_cloud(layer,w*.61,h*.13,w*.15,colors,-math.sin(t*.6)*w*.012); _composite(img,layer)
    if "sun" in objects:
        layer=_layer((w,h)); _draw_sun(layer,w*.72,h*.32,min(w,h)*.095,t,colors); _composite(img,layer)
    if "moon" in objects:
        layer=_layer((w,h)); _draw_moon(layer,w*.72,h*.28,min(w,h)*.085,colors,t); _composite(img,layer)
    if "ocean" in objects:
        layer=_layer((w,h)); _draw_ocean(layer,w,h*.58, int(h*.57),colors,t); _composite(img,layer)
    if "rain" in objects:
        layer=_layer((w,h)); _draw_rain(layer,w,h,t,scene_index+9); _composite(img,layer)
    # Additional scene depth: distant hills, foreground silhouettes, atmospheric particles.
    layer=_layer((w,h)); d=ImageDraw.Draw(layer,"RGBA")
    if "ocean" not in objects:
        d.polygon([(0,h*.72),(w*.18,h*.48),(w*.34,h*.7),(w*.58,h*.42),(w*.82,h*.7),(w,h*.51),(w,h),(0,h)],fill=(*colors[2],220))
    else:
        d.polygon([(0,h*.58),(w*.2,h*.49),(w*.38,h*.57),(w*.58,h*.46),(w*.8,h*.57),(w,h*.48),(w,h*.63),(0,h*.63)],fill=(12,35,52,110))
    for i in range(70):
        x=(i*97+scene_index*31)%w; y=(i*53+int(t*13))%(int(h*.72))
        r=1+(i%3)
        d.ellipse((x-r,y-r,x+r,y+r),fill=(*colors[4],55+i%90))
    _composite(img,layer)
    _subtitle(img,scene.subtitle,w,h)
    return img.convert("RGB")

def render_video(plan: VideoPlan, output: str, fps: int | None = None, progress_callback=None) -> str:
    fps=fps or plan.fps
    output=str(Path(output).resolve()); Path(output).parent.mkdir(parents=True,exist_ok=True)
    ffmpeg=os.getenv("AVS_FFMPEG", "ffmpeg")
    if not _has_ffmpeg(ffmpeg): raise RuntimeError("FFmpeg was not found. Install FFmpeg and set AVS_FFMPEG if needed.")
    with tempfile.TemporaryDirectory(prefix="avs_frames_") as tmp:
        frame_no=0
        for idx,scene in enumerate(plan.scenes):
            count=max(1,int(scene.duration*fps))
            for local in range(count):
                frame=render_frame(scene,plan,local/fps,idx)
                frame.save(os.path.join(tmp,f"frame_{frame_no:07d}.jpg"),quality=92)
                frame_no+=1
            if progress_callback:
                progress_callback((idx + 1) / max(1, len(plan.scenes)))
        cmd=[ffmpeg,"-y","-framerate",str(fps),"-i",os.path.join(tmp,"frame_%07d.jpg"),"-c:v","libx264","-pix_fmt","yuv420p","-movflags","+faststart",output]
        run=subprocess.run(cmd,capture_output=True,text=True)
        if run.returncode: raise RuntimeError("FFmpeg render failed: "+run.stderr[-1800:])
    return output

def _has_ffmpeg(binary):
    try: return subprocess.run([binary,"-version"],capture_output=True).returncode==0
    except OSError: return False
