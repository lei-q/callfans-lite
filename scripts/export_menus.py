#!/usr/bin/env python3
"""把 sys_menu.csv 里 Lite 用到的菜单（社媒 app_id=4、platform app_id=15）导成随安装包发布的 menus.json。
菜单的「谁能看」由 OneCloud 的权限决定，菜单本身的结构（名称、路径、组件、层级、排序）没有地方存在 OneCloud 里，
所以作为只读资源放在安装包里，不再存本机数据库表。用法：scripts/export_menus.py /path/to/sys_menu.csv
"""
import csv, json, sys, pathlib

KEEP_APPS = {'4', '15'}
# 按要求不要的菜单：platform 的 客户管理(3012/3019/3032)、license管理(3013/3020/3033)、产品清单(3014/3021/3034)
DROP_IDS = {'3012', '3013', '3014', '3019', '3020', '3021', '3032', '3033', '3034',
            # 社媒项目里 Lite 不需要的：应用管理(2045/2111)、分组管理(2065)、社媒账号管理(2936)及其按钮，以及因此变空的「系统管理」(2920)
            '2045', '2111', '2061', '2065', '2136', '2936', '2937', '2920'}
# Lite 自己新增、不在 sys_menu.csv 里的菜单（云手机迁入 platform）。重新导出时合并进去。
EXTRA = pathlib.Path(__file__).resolve().parent / 'lite_extra_menus.json'
OUT = pathlib.Path(__file__).resolve().parent.parent / 'backend/framework/src/main/resources/lite/menus.json'

def c(v):
    v = (v or '').strip()
    return v[2:-1] if len(v) >= 3 and v.startswith('="') and v.endswith('"') else v

rows = [{k: c(v) for k, v in r.items()} for r in csv.DictReader(open(sys.argv[1], encoding='utf-8-sig'))]
out = []
for r in rows:
    if r['app_id'] not in KEEP_APPS or r['menu_id'] in DROP_IDS:
        continue
    out.append({
        'menuId': int(r['menu_id']), 'parentId': int(r['parent_id'] or 0), 'appId': int(r['app_id']),
        'menuName': r['menu_name'], 'menuNameZhTw': r.get('menu_name_zh_tw', ''), 'menuNameEnUs': r.get('menu_name_en_us', ''),
        'menuNameViVn': r.get('menu_name_vi_vn', ''), 'menuNameThTh': r.get('menu_name_th_th', ''),
        'orderNum': int(r['order_num'] or 0), 'path': r['path'], 'component': r['component'], 'query': r['query'],
        'isFrame': r['is_frame'], 'isCache': r['is_cache'], 'menuType': r['menu_type'], 'visible': r['visible'],
        'status': r['status'], 'perms': r['perms'], 'icon': r['icon'], 'logoPath': r['logo_path'], 'originId': r['origin_id'],
    })
if EXTRA.exists():
    out += json.loads(EXTRA.read_text(encoding='utf-8'))
out.sort(key=lambda m: (m['parentId'], m['orderNum'], m['menuId']))
OUT.parent.mkdir(parents=True, exist_ok=True)
OUT.write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding='utf-8')
print(f'已导出 {len(out)} 条菜单 → {OUT}')
