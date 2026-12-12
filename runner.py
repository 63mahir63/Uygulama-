import sys, io, traceback, linecache, time
def __run(src, inputs):
    out = io.StringIO()
    pos = [0]
    cnt = [0]
    t0 = time.time()
    class NeedInput(BaseException):
        pass
    class TimeLimit(BaseException):
        pass
    def inp(prompt=""):
        out.write(str(prompt))
        if pos[0] < len(inputs):
            v = inputs[pos[0]]
            pos[0] += 1
            out.write(v + "\n")
            return v
        raise NeedInput()
    def lt(frame, event, arg):
        if event == "line":
            cnt[0] += 1
            if cnt[0] % 2000 == 0 and time.time() - t0 > 10:
                raise TimeLimit()
        return lt
    def tr(frame, event, arg):
        if frame.f_code.co_filename != "<program>":
            return None
        return lt
    linecache.cache["<program>"] = (len(src), None, src.splitlines(True), "<program>")
    g = {"__name__": "__main__", "input": inp}
    o1, o2 = sys.stdout, sys.stderr
    sys.stdout = out
    sys.stderr = out
    need = False
    err = None
    try:
        sys.settrace(tr)
        exec(compile(src, "<program>", "exec"), g)
    except NeedInput:
        need = True
    except SystemExit:
        pass
    except TimeLimit:
        sys.settrace(None)
        err = "RuntimeError: Program çok uzun sürdü, sonsuz döngü olabilir"
    except BaseException:
        sys.settrace(None)
        ls = traceback.format_exc().splitlines(True)
        k = []
        i = 0
        while i < len(ls):
            if '"<exec>"' in ls[i]:
                i += 2 if i + 1 < len(ls) and ls[i + 1].startswith("    ") else 1
                continue
            k.append(ls[i])
            i += 1
        err = "".join(k)
    finally:
        sys.settrace(None)
        sys.stdout = o1
        sys.stderr = o2
    return [out.getvalue(), need, err]

import json, re
def run(src, inputs_json):
    r = __run(src, json.loads(inputs_json))
    if r[2]:
        r[2] = re.sub(r'  File "[^"]*runner\.py", line \d+, in __run\n    exec\(.*\n', '', r[2])
    return json.dumps(r)
