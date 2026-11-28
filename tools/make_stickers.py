"""產生 APP 內建貼圖：Noto Emoji 3D（Apache 2.0）、區域旗幟（公有領域）、自繪動畫 GIF。"""
import json, math, os, random, shutil, sys
from PIL import Image, ImageDraw, ImageFilter

SRC = '/home/claude/assets-src'
OUT = sys.argv[1]  # app/src/main/assets
shutil.rmtree(os.path.join(OUT, 'stickers'), ignore_errors=True)
os.makedirs(os.path.join(OUT, 'stickers'), exist_ok=True)

EMOJI = {
  'celebrate': ('慶祝', [('1f386','煙火'),('1f387','仙女棒'),('1f389','拉炮'),('1f38a','彩球'),('1f388','氣球'),('1f381','禮物'),
                         ('1f382','生日蛋糕'),('1f3c6','獎盃'),('1f947','金牌'),('2728','閃亮'),('1f31f','星星'),('1f525','火'),
                         ('1f4af','100分'),('1f3ee','燈籠'),('1f9e7','紅包'),('1f3b5','音符'),('1f3a4','麥克風'),('1f4e2','大聲公')]),
  'cars':      ('車子', [('1f697','汽車'),('1f699','休旅車'),('1f3ce','跑車'),('1f695','計程車'),('1f68c','公車'),('1f693','警車'),
                         ('1f691','救護車'),('1f692','消防車'),('1f69a','貨車'),('1f3cd','重機'),('1f6f5','機車'),('1f6b2','腳踏車'),
                         ('1f684','高鐵'),('2708','飛機'),('1f680','火箭')]),
  'wear':      ('帽子圍巾', [('1f3a9','紳士帽'),('1f452','遮陽帽'),('1f9e2','棒球帽'),('1f393','學士帽'),('1f451','皇冠'),('26d1','安全帽'),
                         ('1f9e3','圍巾'),('1f9e4','手套'),('1f576','墨鏡'),('1f453','眼鏡'),('1f380','蝴蝶結'),('1f454','領帶'),('1f97d','護目鏡')]),
  'faces':     ('表情', [('1f602','笑哭'),('1f60d','愛心眼'),('1f60e','酷'),('1f973','派對'),('1f914','思考'),('1f631','驚嚇'),
                         ('1f62d','大哭'),('1f44d','讚'),('1f44f','拍手'),('1f64f','拜託'),('2764','愛心'),('1f496','閃亮愛心'),
                         ('1f4a5','碰'),('1f440','眼睛')]),
}

def emoji_path(code):
  d = os.path.join(SRC, 'noto-emoji/3D/png/512')
  for n in (f'emoji_u{code}.png', f'emoji_u{code}_fe0f.png'):
    if os.path.exists(os.path.join(d, n)): return os.path.join(d, n)
  raise SystemExit('missing ' + code)

index = {'categories': []}

# ---- 動畫（自繪） ----
def save_gif(frames, path, ms):
  # GIF 只有 1 位元透明：把半透明像素依 alpha 決定要不要畫，邊緣用預乘顏色
  pal_frames = []
  for f in frames:
    a = f.getchannel('A')
    rgb = f.convert('RGB')  # GIF 沒有半透明：直接用原色，不預乘（避免變暗變灰）
    q = rgb.quantize(colors=255, method=Image.Quantize.FASTOCTREE)
    mask = a.point(lambda v: 255 if v < 90 else 0)
    q.paste(255, mask=mask)
    q.info['transparency'] = 255
    pal_frames.append(q)
  pal_frames[0].save(path, save_all=True, append_images=pal_frames[1:], duration=ms, loop=0,
                     transparency=255, disposal=2, optimize=False)

def fireworks(seed, palette, size=400, n_frames=36):
  rnd = random.Random(seed)
  bursts = []
  for i in range(4):
    cx, cy = rnd.uniform(0.25, 0.75) * size, rnd.uniform(0.22, 0.6) * size
    start = i * n_frames // 4
    color = palette[i % len(palette)]
    parts = []
    for k in range(64):
      ang = 2 * math.pi * k / 64 + rnd.uniform(-0.04, 0.04)
      sp = rnd.uniform(0.7, 1.0) * size * 0.36
      parts.append((ang, sp))
    bursts.append((cx, cy, start, color, parts))
  frames = []
  life = 22
  for f in range(n_frames):
    img = Image.new('RGBA', (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for cx, cy, start, color, parts in bursts:
      t = (f - start) % n_frames
      if t >= life: continue
      p = t / life
      r = 1 - (1 - p) ** 2.2          # 往外衝、慢下來
      fall = (p ** 2) * size * 0.08    # 重力
      alpha = int(255 * (1 - p) ** 0.35)
      if t < 4:
        rad = size * 0.012 * (2 + t)
        d.ellipse([cx - rad, cy - rad, cx + rad, cy + rad], fill=(255, 250, 225, 255))
      for ang, sp in parts:
        x = cx + math.cos(ang) * sp * r
        y = cy + math.sin(ang) * sp * r + fall
        # 拖尾
        r2 = max(0.0, r - 0.22)
        x2 = cx + math.cos(ang) * sp * r2
        y2 = cy + math.sin(ang) * sp * r2 + fall * 0.85
        w = max(2, int(6 * (1 - p)) + 2)
        d.line([(x2, y2), (x, y)], fill=color + (alpha,), width=w)
        rr = w * 0.9
        d.ellipse([x - rr, y - rr, x + rr, y + rr], fill=(255, 255, 235, alpha))
    frames.append(img)
  return frames

def confetti(seed=7, size=400, n_frames=40):
  rnd = random.Random(seed)
  cols = [(239,68,68),(250,204,21),(52,211,153),(59,130,246),(236,72,153),(255,255,255),(45,212,167)]
  pieces = [(rnd.uniform(0, size), rnd.uniform(0, size), rnd.uniform(6, 12), rnd.uniform(3, 6), rnd.choice(cols),
             rnd.uniform(0, 6.28), rnd.uniform(0.15, 0.35), rnd.uniform(-1, 1)) for _ in range(70)]
  frames = []
  for f in range(n_frames):
    img = Image.new('RGBA', (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for x0, y0, w, h, c, ph, spin, drift in pieces:
      y = (y0 + f * size / n_frames) % size          # 剛好一圈，無縫循環
      x = x0 + math.sin(ph + f * 2 * math.pi / n_frames) * 10 + drift * 6
      a = ph + f * spin * 2 * math.pi / n_frames * 4
      ww = abs(math.cos(a)) * w + 1.5
      pts = [(-ww/2, -h/2), (ww/2, -h/2), (ww/2, h/2), (-ww/2, h/2)]
      rot = ph
      pts = [(x + px*math.cos(rot) - py*math.sin(rot), y + px*math.sin(rot) + py*math.cos(rot)) for px, py in pts]
      d.polygon(pts, fill=c + (255,))
    frames.append(img)
  return frames

anim_dir = os.path.join(OUT, 'stickers/anim'); os.makedirs(anim_dir)
anims = [
  ('fireworks_color', '彩色煙火', fireworks(1, [(255,80,80),(255,210,60),(80,200,255),(180,120,255)]), 55),
  ('fireworks_gold', '金色煙火', fireworks(2, [(255,214,102),(255,180,50),(255,240,170)]), 55),
  ('confetti', '彩帶飄落', confetti(), 50),
]
items = []
for id_, name, frames, ms in anims:
  p = os.path.join(anim_dir, id_ + '.gif')
  save_gif(frames, p, ms)
  items.append({'id': f'anim/{id_}', 'name': name, 'file': f'stickers/anim/{id_}.gif', 'gif': True, 'w': 400, 'h': 400})
  # 縮圖（第 12 格）
  th = frames[12].copy(); bg = Image.new('RGBA', th.size, (0,0,0,0)); bg.alpha_composite(th)
  bg.resize((160, 160), Image.LANCZOS).save(os.path.join(anim_dir, id_ + '_thumb.webp'), 'WEBP', quality=85)
  items[-1]['thumb'] = f'stickers/anim/{id_}_thumb.webp'
index['categories'].append({'id': 'anim', 'name': '動畫', 'items': items})

# ---- Emoji 3D ----
for cat, (cname, lst) in EMOJI.items():
  d = os.path.join(OUT, 'stickers', cat); os.makedirs(d)
  items = []
  for code, name in lst:
    im = Image.open(emoji_path(code)).convert('RGBA')
    im.save(os.path.join(d, code + '.webp'), 'WEBP', quality=88, method=6)
    im.resize((160, 160), Image.LANCZOS).save(os.path.join(d, code + '_thumb.webp'), 'WEBP', quality=85)
    items.append({'id': f'{cat}/{code}', 'name': name, 'file': f'stickers/{cat}/{code}.webp', 'thumb': f'stickers/{cat}/{code}_thumb.webp',
                  'w': im.width, 'h': im.height})
  index['categories'].append({'id': cat, 'name': cname, 'items': items})

# ---- 國旗 ----
names = json.load(open(os.path.join(SRC, 'flagnames.json')))
names.update({'TW':'台灣','KP':'北韓','AU':'澳洲','AE':'阿拉伯聯合大公國','BA':'波士尼亞與赫塞哥維納','BD':'孟加拉',
  'CD':'剛果民主共和國','CG':'剛果共和國','DJ':'吉布地','ME':'蒙特內哥羅','ML':'馬利','MT':'馬爾他','KG':'吉爾吉斯','TO':'東加',
  'SZ':'史瓦帝尼','EH':'西撒哈拉','EU':'歐盟','UN':'聯合國','GB-ENG':'英格蘭','GB-SCT':'蘇格蘭','GB-WLS':'威爾斯','GB-NIR':'北愛爾蘭'})
pinned = ['TW','JP','KR','US','GB','FR','DE','IT','ES','CA','AU','NZ','TH','VN','PH','MY','SG','ID','IN','HK','MO','CN','BR','MX','AR','EU','UN']
fd = os.path.join(OUT, 'stickers/flags'); os.makedirs(fd)
codes = [c for c, n in names.items() if n and (('-' not in c) or c.startswith('GB-'))]
codes.sort(key=lambda c: (pinned.index(c) if c in pinned else 999, c))
items = []
for c in codes:
  src = os.path.join(SRC, 'noto-emoji/third_party/region-flags/png', c + '.png')
  if not os.path.exists(src): continue
  im = Image.open(src).convert('RGBA')
  w = 600; h = round(im.height * w / im.width)
  im = im.resize((w, h), Image.LANCZOS)
  im.save(os.path.join(fd, c + '.webp'), 'WEBP', quality=90, method=6)
  th = im.resize((120, round(h * 120 / w)), Image.LANCZOS)
  th.save(os.path.join(fd, c + '_thumb.webp'), 'WEBP', quality=85)
  items.append({'id': f'flags/{c}', 'name': names[c], 'file': f'stickers/flags/{c}.webp', 'thumb': f'stickers/flags/{c}_thumb.webp',
                'w': w, 'h': h, 'code': c})
index['categories'].append({'id': 'flags', 'name': '國旗', 'items': items})

json.dump(index, open(os.path.join(OUT, 'stickers/index.json'), 'w'), ensure_ascii=False, indent=0)
print({c['name']: len(c['items']) for c in index['categories']})
