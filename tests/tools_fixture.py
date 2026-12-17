"""Isolated API fixture for native UI QA; never contacts the real service."""
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler
import json, threading, struct, zlib
from urllib.parse import urlsplit,parse_qs

def png(width=32,height=32,landscape=False):
 def chunk(t,b):return struct.pack('!I',len(b))+t+b+struct.pack('!I',zlib.crc32(t+b)&0xffffffff)
 rows=[]
 for y in range(height):
  pixels=bytearray()
  for x in range(width):
   edge=x<12 or y<12 or x>=width-12 or y>=height-12
   pixels.extend((244,216,0) if edge else ((35+x*85//width,80+y*85//height,145) if landscape else (40+x*55//width,130,100+y*70//height)))
  rows.append(b'\0'+pixels)
 return b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('!2I5B',width,height,8,2,0,0,0))+chunk(b'IDAT',zlib.compress(b''.join(rows)))+chunk(b'IEND',b'')
PORTRAIT=png(600,900);LANDSCAPE=png(900,600,True)
PAW_IMAGE_FAIL=False
VIDEO_BYTES=None
LAST_MEDIA_QUERY={}
PNG=png();EVENTS=[];TAGS=[dict(id=1,name='Alpha',namespace='general',count=2),dict(id=2,name='Beta',namespace='artist',count=3),dict(id=3,name='Unused',namespace='general',count=0)]
MEDIA=[dict(id=i,title='QA media %02d'%i,media_type='manga',cover_path='qa.png',duration=10,progress=0,rating=0,favorite=False,view_status='unviewed',tags=[],is_missing=False,absolute_path='/qa/media/%d'%i,source_url='',source_site='local',file_size=100,width=32,height=32,page_count=2) for i in range(1,56)]
USERS=[dict(id=1,username='QA',is_admin=True,is_active=True,created_at='2026-10-01'),dict(id=2,username='guest',is_admin=False,is_active=True,created_at='2026-10-01')]
SOURCES=[dict(id=i,source_type=t,name=t.upper(),favorites_url='http://qa.invalid/favorites',download_root_path='/qa/downloads',status='ok',cookie_saved=True,auto_sync_enabled=False,auto_sync_interval_hours=24) for i,t in [(1,'wnacg'),(2,'asmr')]]
FAVORITES=[dict(id=i,source_id=1 if i<30 else 2,source_type='wnacg' if i<30 else 'asmr',title='QA external %02d'%i,category_name='测试分类',local_media_id=1 if i==1 else None,url='https://qa.invalid/%d'%i) for i in range(1,56)]
FOLDERS=[dict(id=1,path='/qa/library',scan_mode='manga',thumbnail_enabled=True,thumbnail_interval=1,status='idle')]
XSOURCE=dict(id=1,name='X QA',download_root_path='/qa/x',cookie_saved=True,auto_sync_enabled=False,auto_sync_interval_hours=24)
XSTATS=dict(total_posts=2,completed_posts=0,failed_posts=1,skipped_posts=0,total_media=2,downloaded_media=0)
JOBS={};JOB_POLLS={};PAIR_STATUS='pending';PROXY='';PAW_CONNECTED=True
CREATOR=dict(service='patreon',creator_id='qa',creator_name='QA creator')
LIBRARY_CREATOR=dict(kind='artist',key='a:qa-native',display_name='QA Library Creator',screen_name='',media_count=8,cover_path='qa.png')
CREATOR_WORKS=[dict(MEDIA[0],id=600+i,title='QA creator work %02d'%i) for i in range(1,9)]
CREATOR_QA=dict(list_fail=False,detail_fail=False,list_requests=0,detail_requests=0)
PAW_POST=dict(post_key='pawchive:patreon:qa:1',service='patreon',creator_id='qa',post_id='1',title='QA post',creator_name='QA creator',published_at='2026-10-01',reported_attachment_count=2,attachments=[dict(attachment_key='a1',filename='image1.png',media_type='image',stream_ref='qa1',preview_ref='qa1',availability='playable'),dict(attachment_key='a2',filename='image2.png',media_type='image',stream_ref='qa2',preview_ref='qa2',availability='playable')])

def job(kind):
 key=kind+'-qa';JOBS[key]=dict(job_id=key,status='running',total=2,completed=0,failed=0,message='QA task',source_id=1);JOB_POLLS[key]=0
 return JOBS[key]
class H(BaseHTTPRequestHandler):
 def log_message(self,*args):pass
 def send(self,data,code=200,total=None):
  raw=json.dumps(data,ensure_ascii=False).encode();self.send_response(code);self.send_header('Content-Type','application/json; charset=utf-8')
  if total is not None:self.send_header('X-Total-Count',str(total))
  self.end_headers();self.wfile.write(raw)
 def urlpath(self):return urlsplit(self.path).path
 def qs(self):return parse_qs(urlsplit(self.path).query)
 def do_GET(self):
  global PAW_IMAGE_FAIL
  p=self.urlpath();q=self.qs();offset=int(q.get('offset',[0])[0]);limit=int(q.get('limit',[24])[0])
  if p=='/qa/paw-image-failure':
   PAW_IMAGE_FAIL=q.get('enabled',['false'])[0]=='true';return self.send(dict(ok=True))
  if p=='/qa/creators':
   for flag in ('list_fail','detail_fail'):
    if flag in q:CREATOR_QA[flag]=q[flag][0]=='true'
   if q.get('reset',['false'])[0]=='true':CREATOR_QA.update(list_requests=0,detail_requests=0)
   return self.send(CREATOR_QA)
  if p=='/mobile/creators':
   CREATOR_QA['list_requests']+=1
   if CREATOR_QA['list_fail']:return self.send(dict(detail='QA creator list unavailable'),503)
   items=[LIBRARY_CREATOR]
   if 'kind' in q:items=[c for c in items if c['kind']==q['kind'][0]]
   if 'search' in q:items=[c for c in items if q['search'][0].casefold() in c['display_name'].casefold()]
   return self.send(items)
  if p=='/mobile/creators/detail':
   CREATOR_QA['detail_requests']+=1
   if CREATOR_QA['detail_fail']:return self.send(dict(detail='QA creator detail unavailable'),503)
   if q.get('key',[''])[0]!=LIBRARY_CREATOR['key']:return self.send(dict(detail='Creator not found'),404)
   return self.send(dict(creator=LIBRARY_CREATOR,media=CREATOR_WORKS))
  if p=='/events':return self.send(EVENTS)
  if p=='/auth/me':return self.send(USERS[0])
  if p=='/auth/status':return self.send(dict(has_users=True))
  if p=='/mobile/manga/2/pages':return self.send(dict(total_pages=8))
  if p.startswith('/mobile/manga/2/page/'):
   self.send_response(200);self.send_header('Content-Type','image/png');self.end_headers()
   self.wfile.write(LANDSCAPE if p.endswith(('/2','/5')) else PORTRAIT);return
  if p in ('/mobile/stream/3','/mobile/stream/4'):
   self.send_response(200);self.send_header('Content-Type','image/png');self.end_headers()
   self.wfile.write(PORTRAIT if p.endswith('/3') else LANDSCAPE);return
  if p=='/mobile/stream/55' and VIDEO_BYTES is not None:
   self.send_response(200);self.send_header('Content-Type','video/mp4');self.send_header('Content-Length',str(len(VIDEO_BYTES)))
   self.end_headers();self.wfile.write(VIDEO_BYTES);return
  if p=='/qa/last-media-query':return self.send(LAST_MEDIA_QUERY)
  if p in ['/media','/mobile/media']:
   LAST_MEDIA_QUERY.clear()
   LAST_MEDIA_QUERY.update(sort=q.get('sort',['date'])[0],seed=q.get('seed',[''])[0],offset=offset)
   items=MEDIA
   for key in ('media_type','view_status','source_site'):
    if key in q:items=[m for m in items if m[key]==q[key][0]]
   if 'favorite' in q:items=[m for m in items if m['favorite']==(q['favorite'][0]=='true')]
   if 'search' in q:items=[m for m in items if q['search'][0].casefold() in m['title'].casefold()]
   if q.get('sort')==['random']:
    seed=int(q['seed'][0])
    items=sorted(items,key=lambda m:((m['id']*((seed%9973)+131)+seed*37)%1000003,m['id']))
   return self.send(items[offset:offset+limit],total=len(items))
  if p.startswith('/media/') and p.count('/')==2:return self.send(next(m for m in MEDIA if m['id']==int(p.split('/')[-1])))
  if p.startswith('/mobile/media/') and p.count('/')==3:return self.send(next(m for m in MEDIA if m['id']==int(p.split('/')[-1])))
  if p=='/tags':return self.send(TAGS)
  if p=='/users':return self.send(USERS)
  if p=='/folders':return self.send(FOLDERS)
  if p=='/search-folder':return self.send(dict(results=['/qa/library']))
  if p=='/external/proxy':return self.send(dict(proxy=PROXY))
  if p=='/external/sources':return self.send(SOURCES)
  if p=='/external/favorites':
   items=[f for f in FAVORITES if f['source_type']==q.get('source_type',['wnacg'])[0]]
   return self.send(items[offset:offset+limit],total=len(items))
  if p.endswith('/qa-retry') and PAW_IMAGE_FAIL:return self.send(dict(detail='QA image unavailable'),503)
  if p in ('/mobile/thumbnails/timeline.vtt','/mobile/thumbnails/timeline_0.jpg'):
   if self.headers.get('Authorization')!='Bearer qa-token':return self.send({},401)
   index=p.endswith('.vtt')
   data=(b'WEBVTT\n\n00:00:00.000 --> 00:00:10.000\ntimeline_0.jpg#xywh=0,0,16,16\n\n'
         b'00:00:10.000 --> 00:00:20.000\ntimeline_0.jpg#xywh=16,0,16,16\n') if index else PNG
   self.send_response(200);self.send_header('Content-Type','text/vtt' if index else 'image/png')
   self.end_headers();self.wfile.write(data);return
  if p.startswith('/mobile/thumbnails/') or p.endswith('/cover') or '/pawchive/media/' in p:
   self.send_response(200);self.send_header('Content-Type','image/png');self.end_headers();self.wfile.write(LANDSCAPE if p.endswith('/qa2') else PORTRAIT if p.endswith(('/qa1','/qa-retry')) else PNG);return
  if p=='/stats/preferences':
   days=int(q.get('days',['30'])[0])
   trend=[dict(day='2026-12-%02d'%(i%28+1),video=i*20,manga=10) for i in range(days)]
   done=dict(id=3,title='QA video',media_type='video',completed_at='2026-12-04T08:30:00')
   return self.send(dict(views=2,works=2,completions=2,trend=trend,finished=[done],ratings=[],favorites=[],
      tags=[],authors=[],repeat=[],worth=[],idle=[],idle_count=0,idle_bytes=0))
  if p=='/stats/overview':return self.send(dict(total=55,total_size_bytes=1073741824,favorites=2,average_rating=4.5,total_duration_seconds=7200,by_type=dict(manga=55),view_status=dict(unviewed=55)))
  if p=='/stats/distribution':return self.send(dict(by_source=dict(local=55),rating_histogram={'5':2,'0':53},growth=[dict(month='2026-10',added=55,cumulative=55)]))
  if p=='/stats/activity':return self.send(dict(total=3,max=3,to_date='2026-10-01',buckets=[dict(date='2026-10-01',count=3)],by_type=dict(manga=[dict(date='2026-10-01',count=3)])))
  if p=='/stats/attention':return self.send(dict(dusty=[MEDIA[0]],unrated=[MEDIA[1]]))
  if p=='/stats/highlights':return self.send(dict(top_creators=[],top_tags=[dict(name='QA',namespace='general',count=2)],top_videos=[MEDIA[2]]))
  if p=='/auto-sync/logs':return self.send([dict(started_at='2026-10-01',status='ok',message='QA sync completed')])
  if p=='/x/sources':return self.send([XSOURCE])
  if p.endswith('/stats') and p.startswith('/x/'):return self.send(XSTATS)
  if p.endswith('/posts') and p.startswith('/x/'):return self.send([dict(id=1,tweet_id='1',full_text='QA X post',author_screen_name='qa',status='pending')])
  if p.endswith('/active-job'):return self.send(JOBS.get('x-qa'))
  if p.endswith('/active-sync'):return self.send(JOBS.get('x-sync-qa'))
  if p=='/external/pawchive/account/status':return self.send(dict(connected=PAW_CONNECTED))
  if p=='/external/pawchive/account/favorites':return self.send(dict(items=[CREATOR] if PAW_CONNECTED else []))
  if p=='/external/pawchive/posts':return self.send(dict(items=[PAW_POST],next_cursor=None,has_more=False,warnings=[]))
  if p.startswith('/external/pawchive/posts/'):
   post=json.loads(json.dumps(PAW_POST))
   if PAW_IMAGE_FAIL:post['attachments'][0]['stream_ref']='qa-retry'
   return self.send(post)
  if p=='/external/pawchive/downloads':return self.send(dict(items=[j for k,j in JOBS.items() if k.startswith('paw')]))
  if p=='/ai/recommendations/status':return self.send(dict(deepseek_configured=False,key_saved=False,env_key_present=False,model='qa-model',base_url='https://qa.invalid'))
  if p in ['/recommend/manga-profiles/stats','/recommend/manga-metadata/stats']:return self.send(dict(total_manga=55,profiled=2,missing=53,stale=0))
  if p=='/dedup/summary':return self.send(dict(pending_pairs=1 if PAIR_STATUS=='pending' else 0,queue_size=0,checking=0,strong_duplicate=1))
  if p=='/dedup/candidates-page':return self.send(dict(total=1,items=[dict(id=1,status=PAIR_STATUS,similarity=99,level='strong_duplicate',reason='QA checksum matches',existing=MEDIA[0],candidate=MEDIA[1])]))
  if p=='/l2d/models/manifest.json':
   return self.send([dict(id=k,name='QA model '+k,url='/l2d/models/'+k+'.json') for k in ('A','B')])
  if p in ('/l2d/models/A.json','/l2d/models/B.json'):
   if self.headers.get('Authorization')!='Bearer qa-token':return self.send({},401)
   return self.send(dict(title='QA model '+p.split('/')[-1][0]+' ready'))
  if p=='/theme-init.js':
   self.send_response(200);self.send_header('Content-Type','application/javascript');self.end_headers()
   self.wfile.write(b"window.qaThemeReady=true");return
  if p=='/':
   self.send_response(200);self.send_header('Content-Type','text/html');self.end_headers()
   self.wfile.write(b"""<!doctype html><html><head><meta name="viewport" content="width=device-width"><script src="/theme-init.js"></script></head>
   <body><main><div class="bd2-spine-host"></div></main><script>
   const crossCore=location.hash==='#/live2d?game=crosscore&embed=true';
   if(!window.qaThemeReady||(!crossCore&&location.hash!=='#/live2d?game=bd2&embed=true')||localStorage.getItem('he_manager_token')!=='native-session')
     throw new Error('Unexpected web route');
   const req=new XMLHttpRequest();
   req.open("GET",crossCore?"/l2d/models/crosscore/catalog":"http://127.0.0.1:8010/bd2/spine");
   req.onload=()=>{const assets=JSON.parse(req.responseText).assets;
     const target=document.querySelector('.bd2-spine-host');
     target.innerHTML='<button style="min-width:120px;height:70px">'+assets[0].title+'</button>';
     target.firstChild.onclick=()=>target.firstChild.textContent=assets[1].title;};
   req.send();
   </script></body></html>""");return
  if p=='/l2d/':
   self.send_response(200);self.send_header('Content-Type','text/html');self.end_headers()
   self.wfile.write(b"""<html><head><meta name="viewport" content="width=device-width"></head>
   <body><aside class="side-tabs"></aside><div id="model"></div><button class="trigger-tabs">QA trigger</button><script>
   if (localStorage.getItem('he_manager_token') !== 'native-session') throw new Error('session');
   fetch('models/session',{method:'POST'}).then(r=>{if(!r.ok) throw new Error('session');return fetch('models/manifest.json')})
     .then(r=>r.json()).then(models=>{
       const play=m=>fetch(m.url).then(r=>r.json()).then(a=>document.getElementById('model').textContent=a.title);
       for(const m of models) {
         const b=document.createElement('button'); b.textContent=m.name;b.onclick=()=>play(m);
         b.style='height:54px;width:120px';document.querySelector('.side-tabs').append(b);
       }
       play(models[0]);
     });
   </script></body>""");return
  if p=='/l2d/models/crosscore/catalog':
   if self.headers.get('Authorization')!='Bearer qa-token':return self.send({},401)
   return self.send(dict(assets=[dict(title='QA CrossCore'),dict(title='QA tap')]))
  if p=='/bd2/spine' and self.headers.get('Authorization')!='Bearer qa-token':return self.send({},401)
  if p=='/bd2/spine':return self.send(dict(root='/qa/bd2',assets=[
   dict(id='char:a',asset_id='a',title='QA character',kind='char'),
   dict(id='cutscene:b',asset_id='b',title='QA scene',kind='cutscene')]))
  if p=='/bd2/spine/download/status':return self.send(dict(status='idle'))
  key=p.split('/')[-1]
  if key in JOBS:
   JOB_POLLS[key]+=1
   if JOB_POLLS[key]>=2:JOBS[key].update(status='completed',completed=2)
   return self.send(JOBS[key])
  return self.send(dict(detail='Fixture GET missing: '+p),404)
 def body(self):
  if 'chunked' in self.headers.get('Transfer-Encoding',''):
   data=b''
   while True:
    size=int(self.rfile.readline().strip(),16)
    if size==0:self.rfile.readline();break
    data+=self.rfile.read(size);self.rfile.read(2)
   return {'upload_bytes':len(data)}
  data=self.rfile.read(int(self.headers.get('Content-Length',0)))
  if self.headers.get('Content-Type','').startswith('multipart/'):return {'upload_bytes':len(data)}
  return json.loads(data or b'{}')
 def mutate(self):
  if self.urlpath()=='/l2d/models/session':
   return self.send({},200 if self.headers.get('Authorization')=='Bearer qa-token' else 401)
  global PROXY,PAIR_STATUS,PAW_CONNECTED
  p=self.urlpath();b=self.body();EVENTS.append(dict(method=self.command,path=p,body=b))
  if p.startswith('/tags/'):
   id=int(p.split('/')[2]);target=next(t for t in TAGS if t['id']==id)
   if self.command=='PATCH':target.update(b);return self.send(target)
   if p.endswith('/merge'):
    into=next(t for t in TAGS if t['id']==b['target_id']);into['count']+=target['count'];TAGS.remove(target);return self.send(dict(ok=True))
   if self.command=='DELETE':TAGS.remove(target);return self.send(dict(ok=True))
  if p.startswith('/media/'):
   id=int(p.split('/')[2]);m=next(m for m in MEDIA if m['id']==id)
   if p.endswith('/tags'):m['tags'].append(dict(id=10,name=b['name']))
   elif self.command=='PATCH':m.update(b)
   return self.send(m)
  if p=='/users':
   u=dict(id=max(u['id'] for u in USERS)+1,username=b['username'],is_admin=b.get('is_admin',False),is_active=True);USERS.append(u);return self.send(u)
  if p.startswith('/users/'):
   u=next(u for u in USERS if u['id']==int(p.split('/')[-1]))
   if self.command=='DELETE':USERS.remove(u);return self.send(dict(ok=True))
   u.update({k:v for k,v in b.items() if k!='password'});return self.send(u)
  if p=='/external/proxy':PROXY=b.get('proxy','');return self.send(dict(proxy=PROXY))
  if p.startswith('/auto-sync/'):
   if p.endswith('/trigger'):return self.send(dict(ok=True))
   source=XSOURCE if '/x/' in p else SOURCES[0];source.update(b);return self.send(source)
  if p.startswith('/external/sources/'):
   s=next(s for s in SOURCES if s['id']==int(p.split('/')[-1]));s.update(b);return self.send(s)
  if p in ['/external/wnacg/sync','/external/asmr/sync']:return self.send(dict(source=SOURCES[0 if 'wnacg' in p else 1],synced_count=2))
  if p.endswith('/downloads') and '/pawchive/' not in p:return self.send(job('external'))
  if p.endswith('/downloads/preview'):return self.send(dict(selected_posts=len(b['selections']),supported=2,unsupported=0,already_downloaded=0))
  if p=='/external/pawchive/downloads':return self.send(job('paw'))
  if p=='/external/pawchive/account/login':PAW_CONNECTED=True;return self.send(dict(items=[CREATOR]))
  if p=='/external/pawchive/account/session':PAW_CONNECTED=False;self.send_response(204);self.end_headers();return
  if '/pawchive/account/favorites/' in p:self.send_response(204);self.end_headers();return
  if p.startswith('/x/sources/'):
   if p.endswith('/archive'):return self.send(dict(new_posts=2,existing_posts=0))
   if p.endswith('/sync'):return self.send(job('x-sync'))
   XSOURCE.update(b);return self.send(XSOURCE)
  if p=='/x/imports':return self.send(job('x'))
  if '/x/imports/' in p:
   j=JOBS['x-qa'];j['status']={'pause':'paused','resume':'running','cancel':'canceled'}[p.split('/')[-1]];return self.send(j)
  if p=='/recommend/manga':return self.send(dict(candidate_count=55,ai_enabled=False,recommendations=[dict(media=MEDIA[0],reason='QA preference matched',matched_tags=['QA'],score=99)]))
  if p.endswith('/analyze'):return self.send(job('profiles' if 'profiles' in p else 'metadata'))
  if p.endswith('/resolve'):PAIR_STATUS=b['action'];return self.send(dict(ok=True))
  if p=='/folders':FOLDERS.append(dict(id=2,path=b['path'],status='idle',**{k:v for k,v in b.items() if k!='path'}));return self.send(FOLDERS[-1])
  if p.startswith('/folders/') and self.command=='DELETE':FOLDERS[:]=[f for f in FOLDERS if f['id']!=int(p.split('/')[-1])]
  return self.send(dict(ok=True))
 do_POST=mutate
 do_PUT=mutate
 do_PATCH=mutate
 do_DELETE=mutate
if __name__=='__main__':
 import argparse
 from pathlib import Path
 parser=argparse.ArgumentParser(description=__doc__)
 parser.add_argument('--video',type=Path,help='Optional local MP4 served only at /mobile/stream/55')
 args=parser.parse_args()
 if args.video:
  if not args.video.is_file():parser.error(f'Video fixture does not exist: {args.video}')
  VIDEO_BYTES=args.video.read_bytes()
  if not VIDEO_BYTES:parser.error('Video fixture is empty')
 ThreadingHTTPServer(('127.0.0.1',18010),H).serve_forever()
