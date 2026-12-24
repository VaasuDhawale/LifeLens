import { useCallback, useEffect, useState, type ReactNode } from "react";
import { Aperture, ArrowRight, Check, FolderPlus, HardDrive, ShieldCheck } from "lucide-react";
import { motion } from "framer-motion";
import "./windows.css";

export const windowsApp = import.meta.env.MODE === "windows";
type Bridge = { postMessage: (command:string)=>void; addEventListener: (name:string, fn:(e:MessageEvent)=>void)=>void; removeEventListener: (name:string, fn:(e:MessageEvent)=>void)=>void };
const native = () => (window as unknown as {chrome?:{webview?:Bridge}}).chrome?.webview;
type Folder = { path:string; count:number; online:boolean };
type Model = { installed:boolean; status:string; size:number; done:number; version:string };
type State = { complete:boolean; folders:Folder[]; drives?:string[]; models:Record<string, Model>; state:string; count:number; cancelled:boolean;
  storage:number; free:number; modelBytes:number; progress:Record<string,number>; saved:string[]; choices:Record<string,string> };
const DEFAULT_FOLDERS = ["Desktop","Documents","Downloads","Pictures","Videos"];
const DEFAULT_AI_MODELS = ["text","visual","eng"];
const labels:Record<string,string> = {text:"Semantic AI Search · MiniLM", multilingual:"Multilingual Search · E5 Small", visual:"Visual AI Search · OpenCLIP", eng:"English OCR", mar:"Marathi OCR", hin:"Hindi OCR"};
const mb=(n:number)=> (n/1048576).toLocaleString(undefined,{maximumFractionDigits:1})+" MiB";
const endpoint="/api/v1/desktop";

export async function desktopAction(action:string,value="",model="",confirm=false) {
  const res=await fetch(endpoint,{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({action,value,model,confirm})});
  if(!res.ok) throw new Error((await res.json()).detail || "Couldn't save your changes.");
}
async function load():Promise<State>{
  const res=await fetch(endpoint,{cache:"no-store"});
  if(!res.ok) throw new Error("Cannot reach your local library.");
  return res.json();
}

export function DesktopGate({children}:{children:ReactNode}) {
  const [state,set]=useState<State>();
  const [error,fail]=useState(false);
  const [setup,show]=useState(false);
  useEffect(()=>{
    if(!windowsApp)return;
    function revisit(){ show(true); }
    window.addEventListener("lifelens-setup",revisit);
    load().then(data=>{sessionStorage.setItem("lifelens-saved",JSON.stringify(data.saved));set(data);show(!data.complete)}).catch(()=>fail(true));
    return ()=>window.removeEventListener("lifelens-setup",revisit);
  },[]);
  if(!windowsApp)return <>{children}</>;
  if(!state)return <main className="life ll-loading">{error?<button onClick={()=>location.reload()}>Reconnect to LifeLens</button>:"Opening your library…"}</main>;
  if(!setup)return <>{children}</>;
  return <WindowsPanel page="welcome" finish={()=>show(false)} />;
}

export function WindowsStatusBar(){
  const [data,set]=useState<State>();
  const [busyMsg,say]=useState("");
  const refresh=useCallback(async()=>{try{set(await load())}catch{}},[]);
  useEffect(()=>{
    if(!windowsApp)return;
    void refresh();
    const timer=window.setInterval(refresh,1600);
    return ()=>clearInterval(timer);
  },[refresh]);
  if(!windowsApp || !data)return null;
  const activeModels=Object.entries(data.models).filter(([,m])=>["Queued","Downloading","Paused","Verifying"].includes(m.status));
  const indexing=data.state==="running";
  if(!indexing && activeModels.length===0)return null;
  const dlTotal=activeModels.reduce((sum,[,m])=>sum+m.size,0);
  const dlDone=activeModels.reduce((sum,[,m])=>sum+m.done,0);
  async function run(action:string){
    say("");
    try{await desktopAction(action);await refresh();}catch(e){say(e instanceof Error?e.message:"Action failed.");}
  }
  return <div className="ll-status-bar" role="status">
    {indexing && <div className="ll-status-row">
      <span>Indexing in background · {data.count} ready ({data.progress.processed||0} processed). Basic search works now. Videos are searchable by file name only.</span>
      <button onClick={()=>void run("cancel")}>Cancel indexing</button>
    </div>}
    {activeModels.length>0 && <div className="ll-status-row">
      <span>Downloading AI ({activeModels.map(([k])=>k).join(", ")}) · {mb(dlDone)} / {mb(dlTotal)}</span>
      <progress max={Math.max(1,dlTotal)} value={dlDone}/>
      <button onClick={()=>void run("cancel-models")}>Cancel download</button>
    </div>}
    {busyMsg && <small>{busyMsg}</small>}
  </div>;
}

export function WindowsPanel({page,finish}:{page:string;finish?:()=>void}){
  const welcome=page==="welcome";
  const [step,next]=useState(0);
  const [state,set]=useState<State>();
  const [message,say]=useState("");
  const [selection,select]=useState<string[]>([]);
  const [seeded,seed]=useState(false);
  const [allDrives,setAllDrives]=useState(false);
  const [downloadAi,setDownloadAi]=useState(false);
  const [review,reviewing]=useState(false);
  const [pending,wait]=useState(false);
  const [startup,auto]=useState<boolean>();
  const [model,target]=useState("");
  const refresh=useCallback(async()=>{try{set(await load())}catch{say("Check your local service and try again.")}},[]);
  useEffect(()=>{
    void refresh();
    const timer=window.setInterval(refresh,1600);
    return ()=>clearInterval(timer);
  },[refresh]);
  useEffect(()=>{
    if(!welcome || seeded || !state)return;
    const pre=DEFAULT_FOLDERS.map(name=>state.choices[name]).filter((p):p is string=>Boolean(p) && !state.folders.some(f=>f.path===p));
    select(pre);
    seed(true);
  },[welcome,seeded,state]);
  const command=useCallback(async(action:string,value="",id="",confirm=false)=>{
    say("");
    try{
      await desktopAction(action,value,id,confirm);
      await refresh();
      return true;
    }catch(e){say(e instanceof Error ? e.message:"Please try again.");return false}
  },[refresh]);
  useEffect(()=>{
    const bridge=native();
    function receive(e:MessageEvent){
      const [type,value]=String(e.data).split("|");
      if(type==="folder")select(s=>[...new Set([...s,value])]);
      if(type==="model" && model)void command("Import",value,model);
      if(type==="startup")auto(value==="yes");
    }
    bridge?.addEventListener("message",receive);
    bridge?.postMessage("startup-state");
    return ()=>bridge?.removeEventListener("message",receive);
  },[model,command]);
  if(!state)return <div className="life ll-loading">{message || "Checking local storage…"}</div>;
  const data=state;
  const p=data.progress;
  const installed=Object.keys(labels).filter(k=>data.models[k]?.installed);
  const busy=Object.values(data.models).filter(m=>["Downloading","Paused","Queued","Verifying"].includes(m.status)).length;
  const starterModels=DEFAULT_AI_MODELS.filter(k=>data.models[k] && !data.models[k].installed);
  const starterBytes=starterModels.reduce((sum,k)=>sum+(data.models[k]?.size||0),0);
  const selected=(value:string)=>select(s=>s.includes(value)?s.filter(v=>v!==value):[...s,value]);
  async function allowAndStart(){
    wait(true);
    say("");
    try{
      if(allDrives){
        if(!await command("add-all-drives")){wait(false);return;}
      }else{
        for(const path of selection){
          if(!await command("add",path)){wait(false);return;}
        }
      }
      if(downloadAi && starterModels.length>0){
        for(const id of starterModels){
          await desktopAction("Install","",id);
        }
      }
      if(await command("complete")){
        finish?.();
      }
    }catch(e){
      say(e instanceof Error?e.message:"Please try again.");
    }finally{
      wait(false);
    }
  }
  async function authorize(){
    wait(true);
    for(const path of selection){
      if(!await command("add",path)){ wait(false); return }
      select(s=>s.filter(v=>v!==path));
    }
    reviewing(false);
    wait(false);
    if(welcome)next(3);
  }
  async function clear(action:string,prompt:string,value="",id=""){
    if(!window.confirm(prompt))return;
    if(await command(action,value,id,true)){
      if(["reset","clear","thumbnails"].includes(action) || (action==="remove" && !welcome))location.reload();
    }
  }
  function diagnostics(){
    const report={version:"0.1.1",files:data.count,authorized:data.folders.length,indexBytes:data.storage,models:installed,state:data.state,progress:p};
    const a=document.createElement("a");
    a.href=URL.createObjectURL(new Blob([JSON.stringify(report,null,2)],{type:"application/json"}));
    a.download="LifeLens-diagnostics.json";a.click();setTimeout(()=>URL.revokeObjectURL(a.href),5000);
  }
  const folders=<>
    <p>Pick the folders you want to search. LifeLens skips hidden, system, program, AppData, online-only files, links and protected locations. Videos are searchable by file name only.</p>
    {!review && <div className="ll-grid">{Object.entries(data.choices).map(([label,path])=>
      <button key={label} title={path} disabled={data.folders.some(f=>f.path===path)} aria-pressed={selection.includes(path)} onClick={()=>selected(path)}>
        {selection.includes(path)?<Check/>:<HardDrive/>}{label}</button>)}</div>}
    {data.folders.map(f=><div className="ll-item" key={f.path}><div>{f.path}<small>{f.online?f.count+" files":"Unavailable · index retained"}</small></div>
      <button onClick={()=>void clear("remove","Remove access, indexed content and saved links for this folder? Original files will stay in place.",f.path)}>Remove Folder</button></div>)}
    {selection.map(path=><div className="ll-item" key={path}>{path}<button onClick={()=>selected(path)}>Remove Folder</button></div>)}
    <div className="ll-actions">
      <button onClick={()=>native()?.postMessage("folder")}><FolderPlus/>Add Folder</button>
      {selection.length>0 && <button onClick={()=>reviewing(!review)}>{review?"Edit selection":"Review Selection"}</button>}
      {(welcome || !!selection.length) && <button className="ll-next" disabled={pending} onClick={()=>void authorize()}>{welcome?"Continue":"Allow and index"}</button>}
      {welcome && <button onClick={()=>{select([]);next(3)}}>Skip for Now</button>}
    </div>
  </>;
  const models=<>
    <p>Basic Search works offline now. Optional features run on your CPU. Allow twice the listed space for installation. {mb(data.free)} available.</p>
    <p>For multilingual queries, E5 takes priority over MiniLM. On low-memory PCs, install one feature at a time.</p>
    {Object.entries(labels).map(([id,label])=>{
      const m=data.models[id];
      if(!m)return null;
      const active=["Queued","Downloading","Paused","Cancelling","Verifying"].includes(m.status);
      const act=(action:string)=><button onClick={()=>void command(action,"",id)}>{action}</button>;
      return <div className="ll-item" key={id}>
        <div><strong>{label}</strong><small>{mb(m.size)} · {m.version} · {m.status}</small>
        {active && m.status!=="Verifying" && <progress max={m.size} value={m.done}/>}</div>
        <div className="ll-actions">{active?(m.status==="Cancelling"||m.status==="Verifying"?<small>{m.status}…</small>:<>{act(m.status==="Paused"?"Resume":"Pause")}{act("Cancel")}</>):
        m.installed?<>{act("Repair")}{act("Update")}<button onClick={()=>void clear("Uninstall","Remove this managed model and refresh the local index?","",id)}>Uninstall</button></>:
        <>{act(m.status==="Not installed"?"Install":"Retry")}<button onClick={()=>{target(id);native()?.postMessage("model")}}>Import folder</button></>}</div>
      </div>
    })}
    {welcome && <button className="ll-next" onClick={()=>next(4)}>Continue</button>}
  </>;
  const indexing=<>
    <p>{data.cancelled?"Stopped":data.state} · {data.count} files available · {busy} model operations</p>
    <div className="ll-grid">{Object.entries(p).map(([label,count])=><div key={label}><b>{count}</b> {label}</div>)}</div>
    <p>{data.state==="idle"?"Scan complete or waiting for a folder.":"The total remaining will be known after discovery."}</p>
    <div className="ll-actions">
      {data.state==="running" && <button onClick={()=>void command("pause")}>Pause</button>}
      {data.state!=="running" && <button onClick={()=>void command("resume")}>{data.cancelled||data.state==="paused"?"Resume":"Scan now"}</button>}
      <button onClick={()=>void command("cancel")}>Cancel</button>
      {welcome && <button className="ll-next" onClick={()=>next(5)}>{data.state==="idle"&&!busy?"Continue":"Continue in Background"}</button>}
    </div>
  </>;
  const settings=<>
    <h2>Privacy and Storage</h2><p>{data.count} files · Index {mb(data.storage)} · Models {mb(data.modelBytes)}</p>
    <p>Queries and previews stay in the current session. Closing the window ends indexing. Use the tray to keep it running.</p>
    <div className="ll-actions">
      <button onClick={()=>window.dispatchEvent(new Event("lifelens-setup"))}>Revisit setup</button>
      <button onClick={()=>void clear("clear","Clear this session’s search activity?")}>Clear search history</button>
      <button onClick={()=>void clear("thumbnails","Clear previews and refresh the dashboard?")}>Clear thumbnails</button>
      <button onClick={()=>void clear("reset","Clear all index entries and bookmarks? Folders stay authorized. Resume to rebuild.")}>Reset local index</button>
      <button onClick={diagnostics}>Export sanitized diagnostics</button>
      <button onClick={()=>native()?.postMessage("tray")}>Minimize to tray</button>
      <button disabled={startup===undefined} onClick={()=>native()?.postMessage("startup")}>{startup?"Disable":"Enable"} launch at sign-in</button>
    </div><h2>Manage Folders</h2>{folders}
  </>;
  if(!welcome)return <div className="ll-panel">{message && <p role="alert">{message}</p>}
    {page==="settings"?settings:page==="models"?models:page==="devices"?<><h2>Paired devices</h2><p>No paired devices. Remote access is disabled in this Windows build.</p></>:<><h2>Manage Folders</h2>{folders}<h2>Indexing</h2>{indexing}</>}
  </div>;
  const screens=[
    <><p>Find your files, photos and documents in seconds. Nothing is scanned until you click below.</p>
      <div className="ll-grid">{DEFAULT_FOLDERS.filter(n=>data.choices[n]).map(n=>
        <div key={n} title={data.choices[n]}><Check/> {n}</div>)}
      </div>
      <div className="ll-checks">
        <label><input type="checkbox" checked={allDrives} onChange={e=>setAllDrives(e.target.checked)}/> Add all drives{data.drives?.length?" ("+data.drives.join(", ")+")":""} — skips system, program, hidden and AppData folders (off by default)</label>
        {starterModels.length>0 && <label><input type="checkbox" checked={downloadAi} onChange={e=>setDownloadAi(e.target.checked)}/> Download AI search &amp; OCR in background ({mb(starterBytes)} total · MiniLM, OpenCLIP, English OCR · cancellable)</label>}
      </div>
      <small>Basic search works immediately while indexing runs. Videos are searchable by file name only.</small>
      <div className="ll-actions">
        <button className="ll-next" data-smoke="start" disabled={pending} onClick={()=>void allowAndStart()}>{pending?"Starting…":"Allow and start"} <ArrowRight/></button>
        <button onClick={()=>next(2)}>Choose folders</button>
        <button onClick={()=>next(1)}>Learn About Privacy</button>
      </div></>,
    <><p>Your files stay on your computer. Choose what LifeLens can read and remove access at any time in Settings.</p>
      <p>Basic search works offline. Optional AI downloads require internet, or you can import verified files. Once installed, local AI works offline.</p>
      <p>Remote device access is disabled in this build.</p><button className="ll-next" onClick={()=>next(2)}>Choose folders <ArrowRight/></button></>,
    folders,models,indexing,
    <><p>{data.count} files available for search. {data.state==="running"?"Indexing continues while LifeLens is open.":""}</p>
      <p>{["Basic Search",...installed.map(k=>labels[k])].join(" · ")} · {busy} model operations remaining</p>
      <button className="ll-next" onClick={async()=>{if(await command("complete"))finish?.()}}>Open Dashboard <ArrowRight/></button></>
  ];
  return <main className="life ll-setup">
    <aside><div><Aperture size={34}/> LifeLens AI</div>
      <ol>{["Welcome","Privacy","Folders","AI features","Indexing","Ready"].map((label,i)=><li key={label} aria-current={i===step?"step":undefined}>{i<step?<Check/>:String(i+1).padStart(2,"0")} {label}</li>)}</ol>
      <small><ShieldCheck/> Local search on this PC</small>
    </aside>
    <motion.section className="ll-panel" key={step} initial={{opacity:0,y:12}} animate={{opacity:1,y:0}}>
      <small>SETUP · {step+1} / 6</small>
      <h1>{["Welcome to LifeLens AI","Your library, your choice","Choose your folders","Choose AI features","Indexing your files","Your library is ready"][step]}</h1>
      {message && <p role="alert">{message}</p>}{screens[step]}
      <div className="ll-actions">
        {step>0 && <button className="ll-back" onClick={()=>next(step-1)}>Back</button>}
        {data.complete && finish && <button className="ll-back" onClick={finish}>Return to Dashboard</button>}
      </div>
    </motion.section>
  </main>;
}

