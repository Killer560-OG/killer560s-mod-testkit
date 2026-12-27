"""Gives testkit-logic/tplanding1202-casts.txt.gz what the recording knew and the export dropped, for its AOTV rows: the
range column (every row had been written 12, tuned or not) and a 10th column naming why a row's blocks cannot be what
the server saw ('-' when nothing does). No rule runs a landing law. Needs C:/kmtest/zpb (casts/, iso_*.pkl, shapes.json) and the logger sessions.

range  8 when the session's AOTV answers 7-9 blocks away outnumber those 9.3-13 away, else 12
start  a recorded block overlaps his own box where he cast from
land   a recorded block overlaps his box where the server put him
move   a recorded block overlaps his box at a position he sent in the second after (to the next teleport)
ground he reported ground, in the looked-at blocks, with nothing recorded under his feet
change the server sent air within 1 s of the cast for a recorded block the law reads (to 2 past where he was put)
chat   "There are blocks in the way!", and no recorded block next to the look from 1.5 out to 1 past where he was put
"""
import collections, glob, gzip, json, math, pickle, re

Z = 'C:/kmtest/zpb/'
FX = __file__.replace('\\', '/').rsplit('/', 2)[0] + '/src/gametest/resources/testkit-logic/tplanding1202-casts.txt.gz'
SHAPES = json.load(open(Z + 'shapes.json'))
lines = gzip.open(FX, 'rt').read().split('\n')
pal = lines[0].split(';')
boxes = [SHAPES.get(n) or SHAPES.get(n.replace('minecraft:', '')) or SHAPES.get('minecraft:' + n) for n in pal]
RECS = {}
for g in ('design', 'hold'):
    for x in pickle.load(open(Z + 'iso_%s.pkl' % g, 'rb')):
        P = x['pos']
        RECS[g, x['held'], '%r,%r,%r' % tuple(P[i] - math.floor(P[i]) for i in range(3)), '%r,%r' % tuple(x['look'])] = x
RANGES = {}
UPDATES = {}
LOGS = 'C:/Users/Hunter/.killer560smod/logger/sessions/'


def updates(session):
    """[(ms, cell)] of every block the session logged the server sending air for"""
    if session not in UPDATES:
        out = UPDATES[session] = []
        for seg in glob.glob(LOGS + session + '/seg*'):
            opener = gzip.open if seg.endswith('gz') else open
            try:
                with opener(seg, 'rt', encoding='utf-8', errors='replace') as o:
                    for line in o:
                        q = line.split(' ', 3)
                        if len(q) == 4 and q[2] == 'in' and q[3].startswith(('block ', 'blocks ')):
                            out += [(int(q[0]), (int(a), int(b), int(c)))
                                    for a, b, c in re.findall(r'(-?\d+),(-?\d+),(-?\d+)[ =](?:cave_)?air\b', q[3])]
            except (EOFError, OSError) as e:
                print('trunc', seg, e)
    return UPDATES[session]


def reach(session):
    if session not in RANGES:
        near = far = 0
        for x in pickle.load(open(Z + 'casts/%s.pkl' % session, 'rb')):
            if x['held'] != 'ASPECT_OF_THE_VOID' or x['sneak'] or x['on']:
                continue
            a = [q for q in x['ctx'] if q[0] == 'p' and 25 <= q[1] <= 350]
            if a:
                d = math.dist(a[0][2], x['pos'])
                near += 7 < d <= 9
                far += 9.3 < d <= 13
        RANGES[session] = 8 if near > far else 12
    return RANGES[session]


def overlaps(world, p, height=1.49):
    lo = (p[0] - .29, p[1] + .01, p[2] - .29)
    hi = (p[0] + .29, p[1] + height, p[2] + .29)
    return any(all(c[i] + q[i] < hi[i] and c[i] + q[i + 3] > lo[i] for i in range(3))
               for c, v in world.items() for q in boxes[v])


def tube(x, P):
    yw, pt = map(math.radians, x['look'])
    d = (-math.sin(yw) * math.cos(pt), -math.sin(pt), math.cos(yw) * math.cos(pt))
    at = lambda s: (P[0] + d[0] * s, P[1] + 1.6 + d[1] * s, P[2] + d[2] * s)

    def seen(cell):
        return any(all(math.floor(at(k * .5)[i] - a) <= cell[i] <= math.floor(at(k * .5)[i] + b)
                       for i, (a, b) in enumerate(((1.6, 1.6), (3.2, 2.2), (1.6, 1.6)))) for k in range(28))
    return d, seen


def why(f, x):
    world = {tuple(map(int, c.split('=')[1].split(','))): int(c.split('=')[0]) for c in f[7].split(';')} if f[7] != '-' else {}
    B = tuple(map(math.floor, x['pos']))
    P = tuple(float(v) for v in f[3].split(','))
    rel = lambda p: (p[0] - B[0], p[1] - B[1], p[2] - B[2])
    server = tuple(map(int, f[6].split(',')))
    landed = (server[0] + .5, server[1], server[2] + .5)
    d, seen = tube(x, P)
    out = []
    if overlaps(world, P):
        out.append('start')
    if overlaps(world, landed):
        out.append('land')
    answer = x['ans'][0][1] if x['ans'] else None
    if answer is not None:
        for q in x['ctx']:
            if q[0] == 'p' and q[1] > answer and math.dist(q[2], x['ans'][0][2]) > 1:
                break
            if q[0] != 'm' or not answer < q[1] <= 1000 or not q[2]:
                continue
            p = rel(q[2])
            if overlaps(world, p):
                out.append('move')
            if q[3]:
                under = [(cx, math.floor(p[1] - .05), cz) for cx in {math.floor(p[0] - .3), math.floor(p[0] + .3)}
                         for cz in {math.floor(p[2] - .3), math.floor(p[2] + .3)}]
                low = [(c[0], c[1] - 1, c[2]) for c in under]   # a fence reaches up into the cell above its own
                if all(seen(c) for c in under) and not overlaps(world, (p[0], p[1] - .11, p[2]), .11) \
                        and not any(c in world and any(b[4] > 1 for b in boxes[world[c]]) for c in low):
                    out.append('ground')
    k = round(math.dist(landed, P))
    eye = (P[0], P[1] + 1.62, P[2])
    read = set()
    for n in range(1, k + 3):
        c = tuple(B[i] + math.floor(eye[i] + d[i] * n) for i in range(3))
        read |= {c, (c[0], c[1] - 1, c[2])}
    if any(abs(ms - x['ms']) <= 1000 and c in read and rel(c) in world for ms, c in updates(x['s'])):
        out.append('change')
    if any('in the way' in str(t) for t in x['txt']):
        near = False
        for s in range(3, (k + 1) * 2 + 1):
            c = tuple(math.floor(eye[i] + d[i] * s * .5) for i in range(3))
            near |= any(abs(c[0] - w[0]) <= 1 and abs(c[1] - w[1]) <= 1 and abs(c[2] - w[2]) <= 1 for w in world)
        if not near:
            out.append('chat')
    return '+'.join(sorted(set(out))) or '-'


out = [lines[0]]
tags = collections.Counter()
for line in lines[1:]:
    f = line.split(' ')
    if len(f) < 9:
        out.append(line)
        continue
    f = f[:9]
    tag = '-'
    if f[1] == 'ASPECT_OF_THE_VOID' and f[6] != '-':
        x = RECS[f[0], f[1], f[3], f[4]]
        f[2] = str(reach(x['s']))
        tag = why(f, x)
        tags[tag] += 1
        tags['range ' + f[2]] += 1
    out.append(' '.join(f + [tag]))
open(FX, 'wb').write(gzip.compress('\n'.join(out).encode(), 9, mtime=0))
print(sorted(tags.items()))
