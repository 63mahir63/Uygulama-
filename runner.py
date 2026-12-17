import sys, io, traceback, linecache, time, random, ast
def _val(n):
    """Yalnızca sabit sayılardan oluşan basit ifadeleri hesaplar, olmuyorsa None döner."""
    if isinstance(n, ast.Constant) and isinstance(n.value, int) and not isinstance(n.value, bool):
        return n.value
    if isinstance(n, ast.UnaryOp) and isinstance(n.op, ast.USub):
        v = _val(n.operand)
        return -v if v is not None else None
    if isinstance(n, ast.BinOp) and isinstance(n.op, (ast.Pow, ast.Mult, ast.Add, ast.Sub)):
        a, b = _val(n.left), _val(n.right)
        if a is None or b is None:
            return None
        if isinstance(n.op, ast.Pow):
            if b < 0 or b > 64 or abs(a) > 10**6:
                return None
            return a ** b
        if isinstance(n.op, ast.Mult):
            return a * b
        return a + b if isinstance(n.op, ast.Add) else a - b
    return None

def _guard(src):
    """Telefonu dondurabilecek devasa range, metin ve liste tekrarlarını çalıştırmadan durdurur."""
    try:
        tree = ast.parse(src)
    except Exception:
        return None
    LIM = 10**8
    for n in ast.walk(tree):
        if isinstance(n, ast.Call) and isinstance(n.func, ast.Name) and n.func.id in ("range", "list", "tuple", "set", "bytearray"):
            for a in n.args:
                v = _val(a)
                if v is not None and abs(v) > LIM:
                    return "RuntimeError: Bu sayı çok büyük, program çalıştırılmadı"
        if isinstance(n, ast.BinOp) and isinstance(n.op, ast.Mult):
            for x, y in ((n.left, n.right), (n.right, n.left)):
                if isinstance(x, (ast.List, ast.Constant, ast.Tuple, ast.Name)) and not (isinstance(x, ast.Constant) and isinstance(x.value, (int, float))):
                    v = _val(y)
                    if v is not None and v > LIM:
                        return "RuntimeError: Bu tekrar sayısı çok büyük, program çalıştırılmadı"
        if isinstance(n, ast.BinOp) and isinstance(n.op, ast.Pow):
            r = n.right
            if isinstance(r, ast.Constant) and isinstance(r.value, int) and r.value > 100000:
                return "RuntimeError: Bu üs çok büyük, program çalıştırılmadı"
    return None

def __run(src, inputs):
    bad = _guard(src)
    if bad:
        return ["", False, bad]
    inputs = list(inputs)
    seed = None
    if inputs and str(inputs[0]).startswith("\x01seed:"):
        seed = int(str(inputs[0])[6:])
        inputs = inputs[1:]
    class NeedInput(BaseException):
        pass
    class TimeLimit(BaseException):
        pass
    class OutLimit(BaseException):
        pass
    class SleepLimit(BaseException):
        pass
    class Out(io.StringIO):
        def write(self, s):
            if self.tell() > 200000:
                raise OutLimit()
            return io.StringIO.write(self, s)
    out = Out()
    pos = [0]
    cnt = [0]
    need = [False, 0]
    t0 = time.time()
    orig_sleep = time.sleep
    def safe_sleep(sec=0):
        try:
            over = sec > 10 - (time.time() - t0)
        except TypeError:
            over = False
        if over:
            raise SleepLimit()
        return orig_sleep(sec)
    time.sleep = safe_sleep
    def inp(prompt=""):
        out.write(str(prompt))
        if pos[0] < len(inputs):
            v = inputs[pos[0]]
            pos[0] += 1
            out.write(v + "\n")
            return v
        if not need[0]:
            need[0] = True
            need[1] = out.tell()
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
    err = None
    try:
        if seed is not None:
            random.seed(seed)
        sys.settrace(tr)
        exec(compile(src, "<program>", "exec"), g)
    except NeedInput:
        pass
    except SystemExit:
        pass
    except TimeLimit:
        sys.settrace(None)
        err = "RuntimeError: Program çok uzun sürdü, sonsuz döngü olabilir"
    except SleepLimit:
        sys.settrace(None)
        err = "RuntimeError: Program 10 saniyeden fazla bekliyor (time.sleep), durduruldu"
    except OutLimit:
        sys.settrace(None)
        err = "RuntimeError: Çıktı çok uzun, program durduruldu (sonsuz döngü olabilir)"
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
        time.sleep = orig_sleep
        sys.stdout = o1
        sys.stderr = o2
    text = out.getvalue()
    if need[0]:
        return [text[:need[1]], True, None]
    return [text, False, err]

import json, re
def run(src, inputs_json):
    r = __run(src, json.loads(inputs_json))
    if r[2]:
        r[2] = re.sub(r'  File "[^"]*runner\.py", line \d+, in __run\n    exec\(.*\n', '', r[2])
    return json.dumps(r)

    
