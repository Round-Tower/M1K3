"""Ask the simulator app a newcomer's first question, each in a fresh empty store; save the exact answer.
usage: ask.py <udid> <app> <out.jsonl> <reps> [only-id ...]   Resumes: finished (id, rep) pairs are skipped."""
import json, pathlib, sqlite3, subprocess, sys, time, datetime
udid, app, out, reps, only = sys.argv[1], sys.argv[2], pathlib.Path(sys.argv[3]), int(sys.argv[4]), sys.argv[5:]
import os
Q = json.load(open(os.environ["QS"])) if os.environ.get("QS") else dict(hi="hi", cando="What can you do?", who="who are you", chatgpt="are you chatgpt?", offline="do you work offline?",
  free="is this free?", image="can you generate images?", cat="Give me a name for a grey cat",
  email="write a short email asking my boss for friday off", capital="what's the capital of Australia?",
  photo="explain photosynthesis simply", dinner="what should I cook tonight? I have eggs and spinach",
  joke="tell me a joke", sad="I had a rough day")
sh = lambda *a, **k: subprocess.run(a, capture_output=True, text=True, **k)
done = {(r["id"], r["rep"]) for r in map(json.loads, out.read_text().splitlines())} if out.exists() else set()
sh("xcrun","simctl","install",udid,app)
root = pathlib.Path(sh("xcrun","simctl","get_app_container",udid,"app.m1k3","data").stdout.strip())
args = "-hasChosenBrain YES -selectedBrain mini -voiceMode.companion PhosphorFox -companion.shadingStyle off -brainServe.enabled NO -chatEgressAllowed NO -webSearchEnabled YES -introduction.dismissed YES -chat.autoSpeak NO -memoryAutoCapture NO -avatar.seasonalLooks NO -ApplePersistenceIgnoreState YES".split()
def read(q):
    import shutil, tempfile
    src = root / "Library/Application Support/M1K3-screengrab"
    with tempfile.TemporaryDirectory() as d:                      # a copy: the app holds the live file open
        for p in src.glob("chat-history.sqlite*"): shutil.copy(p, d)
        for (raw,) in sqlite3.connect(f"{d}/chat-history.sqlite").execute("select payload from conversations order by updated_at desc"):
            m = json.loads(raw)
            if len(m) >= 2 and m[0]["text"] == q and m[-1]["role"] == {"assistant": {}}: return m[-1]
for rep in range(reps):
    for qid, q in Q.items():
        if (qid, rep) in done or (only and qid not in only): continue
        sh("xcrun","simctl","terminate",udid,"app.m1k3")
        t0 = time.time(); start = datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        import os
        env = dict(os.environ, SIMCTL_CHILD_M1K3_SCREENGRAB="1", SIMCTL_CHILD_M1K3_SCREENGRAB_PLATE="answer",
                   SIMCTL_CHILD_M1K3_SCREENGRAB_RUN=f"first-{qid}-{rep}-{int(t0)}", SIMCTL_CHILD_M1K3_SCREENGRAB_QUESTION=q)
        sh("xcrun","simctl","launch",udid,"app.m1k3",*args, env=env)
        state = "timeout"
        while time.time() - t0 < 100:
            time.sleep(2)
            log = sh("xcrun","simctl","spawn",udid,"log","show","--start",start,"--style","compact","--predicate",'subsystem == "app.m1k3" AND category == "screengrab"').stdout
            if "plate: answered" in log: state = "answered"; break
            if "plate: failed" in log: state = "failed"; break
        time.sleep(1); m = read(q) or {}
        row = dict(id=qid, rep=rep, q=q, state=state, secs=round(time.time()-t0,1), text=m.get("text",""), tools=m.get("toolsUsed"))
        with out.open("a") as f: f.write(json.dumps(row, ensure_ascii=False)+"\n")
        print(qid, rep, state, row["secs"], repr(row["text"][:90]), flush=True)
