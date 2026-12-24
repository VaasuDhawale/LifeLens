using System;
using System.IO;
using System.Drawing;
using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Net;
using System.Security.Cryptography;
using System.Threading.Tasks;
using System.Windows.Forms;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;
using Microsoft.Win32;
using System.Reflection;
[assembly: AssemblyVersion("0.1.1.0")]
[assembly: AssemblyProduct("LifeLens AI")]

class LifeLens : Form {
    static readonly string Local = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
    static readonly string Base = AppDomain.CurrentDomain.BaseDirectory;
    static string Root = Path.Combine(Local,"LifeLens");
    static bool smoke;
    static FileStream instance;
    Process child;
    string origin, token;
    bool closing, loading;
    int attempts;
    DateTime healthyAt = DateTime.MinValue;
    WebView2 web;
    Label message = new Label { Dock=DockStyle.Fill, TextAlign=ContentAlignment.MiddleCenter, Text="Starting LifeLens AI…" };
    Timer pulse = new Timer { Interval=1500 };
    NotifyIcon tray = new NotifyIcon();
    const string Run = @"Software\Microsoft\Windows\CurrentVersion\Run";

    [STAThread] static int Main(string[] args) {
        Application.EnableVisualStyles();
        smoke=Array.IndexOf(args,"--smoke-test")>=0;
        if(smoke) Root=Path.Combine(Local,"LifeLens-Build","shell-test-"+Guid.NewGuid().ToString("N"));
        try {
            Directory.CreateDirectory(Root);
            instance=new FileStream(Path.Combine(Root,"session.lock"),FileMode.OpenOrCreate,FileAccess.ReadWrite,FileShare.None);
        } catch(IOException) {
            if(!smoke) MessageBox.Show("LifeLens is already running or its profile is locked. Check the taskbar and notification area.");
            return 2;
        }
        using(instance) using(var app=new LifeLens()) {
            Application.Run(app);
            return app.passed ? 0 : 1;
        }
    }
    bool passed;
    LifeLens() {
        Text="LifeLens AI";
        Icon=Icon.ExtractAssociatedIcon(Application.ExecutablePath);
        BackColor=Color.FromArgb(222,231,228);
        ForeColor=Color.FromArgb(13,51,44);
        Font=new Font("Segoe UI",13);
        MinimumSize=new Size(700,540);
        Size=new Size(1320,880);
        StartPosition=FormStartPosition.CenterScreen;
        Controls.Add(message);
        tray.Icon=Icon;
        tray.Text=Text;
        tray.DoubleClick+=delegate { Show(); Activate(); tray.Visible=false; };
        tray.ContextMenu=new ContextMenu(new MenuItem[]{new MenuItem("Open LifeLens",delegate{Show();Activate();tray.Visible=false;}),
            new MenuItem("Exit",delegate{Close();})});
        if(smoke){ShowInTaskbar=false;Opacity=0;}
        Shown+=async delegate { await Start(); };
        pulse.Tick+=async delegate {
            if(!loading && !closing && child!=null && child.HasExited){
                if(healthyAt!=DateTime.MinValue && (DateTime.UtcNow-healthyAt).TotalSeconds>=60) attempts=0;
                Log("backend_exited_restarting");
                await Start();
            }
        };
        FormClosing+=delegate {
            closing=true; pulse.Stop(); tray.Dispose();
            if(web!=null) web.Dispose();
            Stop();
        };
    }
    void Stop() {
        if(child==null) return;
        try {
            if(!child.HasExited) {
                child.StandardInput.Close();
                if(!child.WaitForExit(5500)) {child.Kill(); child.WaitForExit(2000);}
            }
        } catch(InvalidOperationException){}
        child.Dispose();child=null;
    }
    void Log(string code){
        try {
            Directory.CreateDirectory(Path.Combine(Root,"Logs"));
            File.AppendAllText(Path.Combine(Root,"Logs","startup.log"), DateTime.UtcNow.ToString("s")+" "+code+Environment.NewLine);
        }catch(IOException){}
    }
    async Task Start() {
        if(loading || closing) return;
        loading=true;
        pulse.Stop();
        message.BringToFront();
        if(web!=null){ web.Dispose(); web=null; }
        Stop();
        while(!closing && attempts<4){
            var timer=Stopwatch.StartNew();
            if(attempts>0) {
                message.Text="Reconnecting to your local library…";
                await Task.Delay(1000 << (attempts-1));
                if(closing)return;
            }
            attempts++;
            try {
                var bytes=new byte[32];
                using(var rng=RandomNumberGenerator.Create()) rng.GetBytes(bytes);
                token=BitConverter.ToString(bytes).Replace("-","");
                var start=new ProcessStartInfo(Path.Combine(Base,@"runtime\python.exe"),"-IB -m desktop.server"){
                    UseShellExecute=false,CreateNoWindow=true,WorkingDirectory=Base,
                    RedirectStandardInput=true,RedirectStandardOutput=true,RedirectStandardError=true
                };
                start.EnvironmentVariables["LIFELENS_PROFILE"]=Root;
                start.EnvironmentVariables["HF_HUB_OFFLINE"]="1";
                start.EnvironmentVariables["HF_HUB_DISABLE_TELEMETRY"]="1";
                start.EnvironmentVariables["HF_HOME"]=Path.Combine(Root,"Cache","hf");
                start.EnvironmentVariables["TORCH_HOME"]=Path.Combine(Root,"Cache","torch");
                start.EnvironmentVariables["OMP_NUM_THREADS"]="2";
                start.EnvironmentVariables["PATH"]=Path.Combine(Base,"runtime")+";"+Environment.SystemDirectory+";"+Environment.GetFolderPath(Environment.SpecialFolder.Windows);
                child=Process.Start(start);
                child.BeginErrorReadLine();
                child.StandardInput.WriteLine(token);child.StandardInput.Flush();
                var read=child.StandardOutput.ReadLineAsync();
                if(await Task.WhenAny(read,Task.Delay(60000))!=read) throw new TimeoutException();
                int port=int.Parse(await read);
                if(closing)return;
                var drain=child.StandardOutput.ReadToEndAsync();
                origin="http://127.0.0.1:"+port;
                bool ready=false;
                for(int i=0;i<40 && !child.HasExited;i++){
                    try {
                        var req=(HttpWebRequest)WebRequest.Create(origin+"/api/v1/health");
                        req.Proxy=null; req.AllowAutoRedirect=false;
                        req.Headers.Add("X-LifeLens",token);
                        using(var res=await req.GetResponseAsync())
                        using(var sr=new StreamReader(res.GetResponseStream())){
                            var status=await sr.ReadToEndAsync();
                            ready=status.Contains("\"app_name\":\"LifeLens AI\"") && status.Contains("\"basic\":true") && status.Contains("\"version\":\"0.1.1\"");
                        }
                        if(ready) break;
                    }catch(WebException){}
                    await Task.Delay(150);
                }
                if(!ready) throw new InvalidOperationException();
                Log("service_ready_ms="+timer.ElapsedMilliseconds);
                healthyAt=DateTime.UtcNow;
                await Browser();
                passed=true;loading=false;pulse.Start();
                if(smoke){
                    passed=false;
                    for(int i=0;i<70;i++){
                        await Task.Delay(200);
                        string state=await web.CoreWebView2.ExecuteScriptAsync("document.body.innerText.includes('Welcome to LifeLens AI')");
                        if(state=="true"){
                            Log("onboarding_ms="+timer.ElapsedMilliseconds);
                            await web.CoreWebView2.ExecuteScriptAsync("document.querySelector('.skip-intro')?.click()");
                            if(!await SmokeWait("Allow and start")) break;
                            if(!await SmokeWait("Videos are searchable by file name only.")) break;
                            if(await web.CoreWebView2.ExecuteScriptAsync("[...document.querySelectorAll('input[type=checkbox]')].some(x=>x.checked)")!="false"){ Log("smoke_checkbox_default_checked"); break; }
                            if(!await SmokeStep("Welcome to LifeLens AI","Learn About Privacy")) break;
                            if(!await SmokeStep("Your files stay","Choose folders")) break;
                            if(!await SmokeStep("Choose your folders","Skip for Now")) break;
                            if(!await SmokeStep("Choose AI features","Continue")) break;
                            if(!await SmokeStep("Indexing your files","Continue")) break;
                            if(!await SmokeStep("Your library is ready","Open Dashboard")) break;
                            if(!await SmokeWait("Find anything.")) break;
                            await web.CoreWebView2.ExecuteScriptAsync("document.querySelector('[aria-label=\"Settings\"]')?.click()");
                            if(!await SmokeStep("Privacy and Storage","Revisit setup")) break;
                            if(!await SmokeStep("Welcome to LifeLens AI","Return to Dashboard")) break;
                            if(!await SmokeWait("Find anything.")) break;
                            passed=true; Log("onboarding_all_6_and_revisit_ok"); break;
                        }
                    }
                    Close();
                }
                return;
            }catch(Exception e){
                if(closing)return;
                Log("startup_"+e.GetType().Name);
                Stop();
                if(e is WebView2RuntimeNotFoundException) break;
            }
        }
        if(!closing){
            if(!smoke)MessageBox.Show("LifeLens could not start. Check free disk space and Microsoft Edge WebView2, then reopen LifeLens. See the startup log under Local AppData → LifeLens → Logs.","LifeLens AI");
            Close();
        }
    }

    async Task<bool> SmokeWait(string marker){
        string js="document.body.innerText.includes('"+marker.Replace("'","\\'")+"')";
        for(int i=0;i<50;i++){
            if(await web.CoreWebView2.ExecuteScriptAsync(js)=="true") return true;
            await Task.Delay(150);
        }
        Log("smoke_missing_"+marker.Replace(" ","_"));
        return false;
    }
    async Task<bool> SmokeStep(string marker,string button){
        if(!await SmokeWait(marker)) return false;
        Log("smoke_seen_"+marker.Replace(" ","_"));
        string js="(()=>{const b=[...document.querySelectorAll('button')].find(x=>x.innerText.trim().includes('"+button.Replace("'","\\'")+"'));if(!b)return false;b.click();return true;})()";
        if(await web.CoreWebView2.ExecuteScriptAsync(js)!="true"){
            Log("smoke_no_btn_"+button.Replace(" ","_"));
            return false;
        }
        await Task.Delay(250);
        return true;
    }

    async Task Browser(){
        web=new WebView2 { Dock=DockStyle.Fill, AllowExternalDrop=false };
        Controls.Add(web);
        var env=await CoreWebView2Environment.CreateAsync(null,Path.Combine(Root,"Cache","WebView"));
        var options=env.CreateCoreWebView2ControllerOptions();
        options.IsInPrivateModeEnabled=true;
        await web.EnsureCoreWebView2Async(env,options);
        var core=web.CoreWebView2;
        core.Settings.AreDevToolsEnabled=false;
        core.Settings.AreHostObjectsAllowed=false;
        core.Settings.AreDefaultContextMenusEnabled=false;
        core.Settings.IsPasswordAutosaveEnabled=false;
        core.Settings.IsGeneralAutofillEnabled=false;
        core.Settings.AreBrowserAcceleratorKeysEnabled=false;
        core.PermissionRequested+=(s,e)=>e.State=CoreWebView2PermissionState.Deny;
        core.NewWindowRequested+=(s,e)=>e.Handled=true;
        core.NavigationStarting+=(s,e)=>{if(e.Uri!=origin+"/")e.Cancel=true;};
        core.AddWebResourceRequestedFilter("*",CoreWebView2WebResourceContext.All);
        core.WebResourceRequested+=(s,e)=>{
            if(e.Request.Uri.StartsWith(origin+"/",StringComparison.Ordinal) && child!=null && !child.HasExited)
                e.Request.Headers.SetHeader("X-LifeLens",token);
            else e.Response=env.CreateWebResourceResponse(null,403,"Blocked","");
        };
        core.WebMessageReceived+=(s,e)=>{
            if(e.Source!=origin+"/")return;
            string cmd=e.TryGetWebMessageAsString();
            if(cmd=="folder" || cmd=="model"){
                using(var dialog=new FolderBrowserDialog{Description=cmd=="folder"?"Choose a folder for LifeLens":"Select the model folder",ShowNewFolderButton=false}){
                    if(dialog.ShowDialog(this)==DialogResult.OK)core.PostWebMessageAsString(cmd+"|"+dialog.SelectedPath);
                }
            } else if(cmd=="tray" && !smoke) {
                tray.Visible=true;Hide();
            } else if(cmd=="startup-state") {
                using(var key=Registry.CurrentUser.OpenSubKey(Run))core.PostWebMessageAsString("startup|"+(key!=null && key.GetValue("LifeLens")!=null?"yes":"no"));
            } else if(cmd=="startup" && !smoke) {
                using(var key=Registry.CurrentUser.CreateSubKey(Run)){
                    if(key.GetValue("LifeLens")==null)key.SetValue("LifeLens","\""+Application.ExecutablePath+"\"");
                    else key.DeleteValue("LifeLens",false);
                    core.PostWebMessageAsString("startup|"+(key.GetValue("LifeLens")!=null?"yes":"no"));
                }
            }
        };
        core.Navigate(origin+"/"); web.BringToFront();
    }
}
