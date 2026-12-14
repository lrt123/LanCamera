import ctypes as c, io, os, queue, secrets, socket, threading, tkinter as tk
from tkinter import ttk, filedialog
from pathlib import Path
from datetime import datetime
import json, uuid, tempfile
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler
from urllib.parse import urlencode
from PIL import Image, ImageTk
import qrcode
from ctypes import wintypes as w
TOKEN=secrets.token_hex(4); events=queue.Queue(); lock=threading.Lock(); pending=False
hotkey_events=queue.SimpleQueue()

def pairing_qr(url, code):
 payload='lancamera://pair?'+urlencode({'url':url,'code':code})
 qr=qrcode.QRCode(box_size=5,border=4)
 qr.add_data(payload)
 return qr.make_image(fill_color='black',back_color='white').get_image().convert('RGB')
config=Path(os.environ.get('LOCALAPPDATA',str(Path.home())))/'LANCamera'/'settings.json'
folder=Path.home()/'Pictures'/'LANCamera'
try: folder=Path(json.loads(config.read_text(encoding='utf-8'))['folder'])
except (OSError, ValueError, KeyError, TypeError): pass

def save_photo(data, target):
 target.mkdir(parents=True,exist_ok=True)
 name=datetime.now().strftime('%Y%m%d_%H%M%S_%f')+'_'+uuid.uuid4().hex[:8]+'.jpg'
 dest=target/name
 fd,tmp=tempfile.mkstemp(dir=target,suffix='.part')
 try:
  with os.fdopen(fd,'wb') as f: f.write(data); f.flush(); os.fsync(f.fileno())
  os.replace(tmp,dest)
 finally:
  if os.path.exists(tmp): os.unlink(tmp)
 return dest

def choose_folder():
 global folder
 selected=filedialog.askdirectory(initialdir=str(folder) if folder.is_dir() else str(Path.home()))
 if not selected: return
 try:
  config.parent.mkdir(parents=True,exist_ok=True)
  config.write_text(json.dumps({'folder':selected},ensure_ascii=False),encoding='utf-8')
  with lock: folder=Path(selected)
  folder_text.set(selected)
 except OSError as e: status.set(str(e))

def open_folder():
 try: folder.mkdir(parents=True,exist_ok=True); os.startfile(folder)
 except OSError as e: status.set(str(e))

class Handler(BaseHTTPRequestHandler):
 def do_GET(self):
  global pending
  if self.headers.get('X-Token')!=TOKEN: self.send_error(403); return
  if self.path!='/poll': self.send_error(404); return
  with lock: result=b'1' if pending else b'0'; pending=False
  self.send_response(200); self.end_headers(); self.wfile.write(result)
 def do_POST(self):
  if self.headers.get('X-Token')!=TOKEN: self.send_error(403); return
  if self.path!='/photo': self.send_error(404); return
  try:
   n=int(self.headers.get('Content-Length','0'))
   if not 0<n<=40*1024*1024: raise ValueError()
   self.connection.settimeout(15); data=self.rfile.read(n)
   with Image.open(io.BytesIO(data)) as im:
    if im.format!='JPEG': raise ValueError()
    im.load()
  except Exception: self.send_error(400); return
  try:
   with lock: target=folder
   dest=save_photo(data,target)
  except OSError as e:
   events.put((None,str(e))); self.send_error(500,'Save failed'); return
  events.put((data,str(dest))); self.send_response(200); self.end_headers()
 def log_message(self,*args): pass

def clipboard(data):
 from PIL import ImageOps
 with Image.open(io.BytesIO(data)) as im:
  buf=io.BytesIO(); ImageOps.exif_transpose(im).convert('RGB').save(buf,'BMP'); dib=buf.getvalue()[14:]
 k=c.windll.kernel32; u=c.windll.user32
 k.GlobalAlloc.argtypes=[w.UINT,c.c_size_t]; k.GlobalAlloc.restype=c.c_void_p
 k.GlobalLock.argtypes=[c.c_void_p]; k.GlobalLock.restype=c.c_void_p
 k.GlobalUnlock.argtypes=[c.c_void_p]; k.GlobalFree.argtypes=[c.c_void_p]
 u.SetClipboardData.argtypes=[w.UINT,c.c_void_p]; u.SetClipboardData.restype=c.c_void_p
 h=k.GlobalAlloc(2,len(dib))
 if not h: raise RuntimeError('GlobalAlloc failed')
 p=k.GlobalLock(h)
 if not p: k.GlobalFree(h); raise RuntimeError('GlobalLock failed')
 c.memmove(p,dib,len(dib)); k.GlobalUnlock(h)
 if not u.OpenClipboard(root.winfo_id()): k.GlobalFree(h); raise RuntimeError('Clipboard busy')
 try:
  if not u.EmptyClipboard() or not u.SetClipboardData(8,h): k.GlobalFree(h); raise RuntimeError('Clipboard failed')
 finally: u.CloseClipboard()

def trigger():
 global pending
 with lock: pending=True
 status.set('Capture requested — keep phone app open')

def listen_for_hotkey(ready, thread_id):
 user32=c.windll.user32
 thread_id.append(c.windll.kernel32.GetCurrentThreadId())
 registered=user32.RegisterHotKey(None,1,0x4003,0x50)
 if not registered: hotkey_events.put('unavailable')
 ready.set()
 if not registered: return
 try:
  msg=w.MSG()
  while user32.GetMessageW(c.byref(msg),None,0,0)>0:
   if msg.message==0x0312 and msg.wParam==1: hotkey_events.put('capture')
 finally:
  user32.UnregisterHotKey(None,1)

def tick():
 try:
  while True:
   if hotkey_events.get_nowait()=='capture': trigger()
   else: status.set('Hotkey unavailable; use Capture button')
 except queue.Empty: pass
 try:
  while True:
   data,path=events.get_nowait()
   if data is None: status.set('保存失败: '+path); continue
   try:
    if copy_enabled.get(): clipboard(data)
    status.set('已保存: '+path)
   except Exception as e: status.set('已保存: '+path+'；剪贴板失败: '+str(e))
 except queue.Empty: pass
 root.after(100,tick)

if __name__=='__main__':
 root=tk.Tk(); root.title('LAN Camera'); root.minsize(620,400)
 status=tk.StringVar(value='Waiting for phone')
 try:
  s=socket.socket(socket.AF_INET,socket.SOCK_DGRAM); s.connect(('192.0.2.1',80)); ip=s.getsockname()[0]; s.close()
 except OSError: ip='Check ipconfig for your LAN IPv4 address'
 server=ThreadingHTTPServer(('0.0.0.0',8765),Handler); threading.Thread(target=server.serve_forever,daemon=True).start()
 ttk.Label(root,text='手机连接',font=('Segoe UI',16)).pack(pady=12)
 url=f'http://{ip}:8765'
 if not ip.startswith('Check '):
  qr_image=ImageTk.PhotoImage(pairing_qr(url,TOKEN))
  ttk.Label(root,image=qr_image).pack()
  ttk.Label(root,text='打开手机上的 LAN Camera，对准二维码自动连接').pack(pady=(0,6))
 for value in [url,TOKEN]:
  e=ttk.Entry(root,width=55); e.insert(0,value); e.configure(state='readonly'); e.pack(pady=4)
 folder_text=tk.StringVar(value=str(folder)); copy_enabled=tk.BooleanVar(value=True)
 ttk.Label(root,text='照片保存目录').pack()
 ttk.Entry(root,textvariable=folder_text,state='readonly',width=65).pack(pady=4)
 buttons=ttk.Frame(root); buttons.pack()
 ttk.Button(buttons,text='选择文件夹',command=choose_folder).pack(side='left',padx=5)
 ttk.Button(buttons,text='打开文件夹',command=open_folder).pack(side='left',padx=5)
 ttk.Checkbutton(root,text='同时复制到剪贴板',variable=copy_enabled).pack(pady=5)
 ttk.Button(root,text='Capture (Ctrl+Alt+P)',command=trigger).pack(pady=12)
 ttk.Label(root,textvariable=status,wraplength=500).pack()
 ready=threading.Event(); hotkey_thread_id=[]
 hotkey_thread=threading.Thread(target=listen_for_hotkey,args=(ready,hotkey_thread_id),daemon=True)
 hotkey_thread.start()
 ready.wait()
 root.after(100,tick)
 try: root.mainloop()
 finally:
  if hotkey_thread.is_alive():
   c.windll.user32.PostThreadMessageW(hotkey_thread_id[0],0x0012,0,0)
   hotkey_thread.join(timeout=1)
  server.shutdown()
