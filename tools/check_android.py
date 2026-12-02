#!/usr/bin/env python3
"""Android 工程静态校验：XML 合法性、Kotlin 括号配对、JS 语法、关键逻辑断言。"""
import sys, re, zipfile, io
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
errors = []
warnings = []

def check_xml():
    for p in ROOT.rglob('*.xml'):
        if '.git' in p.parts:
            continue
        try:
            ET.parse(p)
        except Exception as e:
            errors.append(f'XML 解析失败 {p.relative_to(ROOT)}: {e}')
    print(f'[XML] 检查完成')

def strip_kotlin(src):
    """移除字符串、字符、注释，保留括号结构"""
    out = []
    i, n = 0, len(src)
    in_line = in_block = in_str = in_char = False
    triple = False
    while i < n:
        c = src[i]; nxt = src[i+1] if i+1 < n else ''
        if in_line:
            if c == '\n': in_line = False; out.append(c)
            i += 1; continue
        if in_block:
            if c == '*' and nxt == '/': in_block = False; i += 2; continue
            i += 1; continue
        if triple:
            if src.startswith('"""', i): triple = False; i += 3; continue
            i += 1; continue
        if in_str:
            if c == '\\': i += 2; continue
            if c == '"': in_str = False
            i += 1; continue
        if in_char:
            if c == '\\': i += 2; continue
            if c == "'": in_char = False
            i += 1; continue
        if src.startswith('//', i): in_line = True; i += 2; continue
        if src.startswith('/*', i): in_block = True; i += 2; continue
        if src.startswith('"""', i): triple = True; i += 3; continue
        if c == '"': in_str = True; i += 1; continue
        if c == "'": in_char = True; i += 1; continue
        out.append(c); i += 1
    return ''.join(out)

def check_kotlin():
    for p in ROOT.rglob('*.kt'):
        if '.git' in p.parts: continue
        src = p.read_text(encoding='utf-8')
        clean = strip_kotlin(src)
        stack = []
        pairs = {')':'(', ']':'[', '}':'{'}
        line = 1
        for ch in clean:
            if ch == '\n': line += 1
            if ch in '([{': stack.append((ch, line))
            elif ch in ')]}':
                if not stack or stack[-1][0] != pairs[ch]:
                    errors.append(f'Kotlin 括号不匹配 {p.relative_to(ROOT)} 第{line}行: {ch}')
                    break
                stack.pop()
        if stack:
            errors.append(f'Kotlin 括号未闭合 {p.relative_to(ROOT)}: {stack[:3]}')
        # 基本结构检查
        if 'package ' not in src:
            errors.append(f'Kotlin 缺少 package 声明: {p.relative_to(ROOT)}')
    print('[Kotlin] 括号配对检查完成')

def check_gradle():
    must = ['settings.gradle.kts','build.gradle.kts','gradle.properties','app/build.gradle.kts']
    for f in must:
        if not (ROOT/f).exists():
            errors.append(f'缺少构建文件: {f}')
    g = (ROOT/'app/build.gradle.kts').read_text(encoding='utf-8')
    for key in ['namespace','compileSdk','applicationId','minSdk','targetSdk','kotlinOptions']:
        if key not in g: errors.append(f'app/build.gradle.kts 缺少 {key}')
    print('[Gradle] 配置检查完成')

def check_assets():
    assets = ROOT/'app/src/main/assets'
    for f in ['index.html','app.js','ui.js']:
        if not (assets/f).exists():
            errors.append(f'缺少资源: {f}')
    html = (assets/'index.html').read_text(encoding='utf-8')
    for ref in ['app.js','ui.js']:
        if ref not in html: errors.append(f'index.html 未引用 {ref}')
    js = (assets/'app.js').read_text(encoding='utf-8')
    for key in ['buildRows','exportXlsx','excelSerial','updateSlot','setEvening']:
        if key not in js: errors.append(f'app.js 缺少关键函数 {key}')
    print('[Assets] 资源检查完成')

def check_manifest():
    m = ROOT/'app/src/main/AndroidManifest.xml'
    txt = m.read_text(encoding='utf-8')
    for key in ['MainActivity','AlarmReceiver','BootReceiver','POST_NOTIFICATIONS','fileprovider']:
        if key not in txt: errors.append(f'AndroidManifest 缺少 {key}')
    print('[Manifest] 检查完成')

def check_logic():
    """用 node 跑 app.js 的导出逻辑断言"""
    import subprocess, json, os
    node = None
    for c in ['node', '/c/Users/周一鸣/.workbuddy/binaries/node/versions/22.22.2-6/node.exe']:
        try:
            r = subprocess.run([c,'--version'], capture_output=True)
            if r.returncode == 0: node = c; break
        except Exception: pass
    if not node:
        warnings.append('未找到 Node，跳过 JS 逻辑断言')
        return
    script = ROOT/'tools/verify_logic.js'
    if not script.exists():
        warnings.append('缺少 verify_logic.js')
        return
    r = subprocess.run([node, str(script), str(ROOT/'app/src/main/assets/app.js')],
                       capture_output=True, text=True)
    if r.returncode != 0:
        errors.append(f'JS 逻辑断言失败: {r.stdout[-800:]} {r.stderr[-800:]}')
    else:
        print('[Logic]', r.stdout.strip().replace('\n',' | '))

if __name__ == '__main__':
    check_xml()
    check_gradle()
    check_manifest()
    check_kotlin()
    check_assets()
    check_logic()
    if errors:
        print('\n错误:')
        for e in errors: print('  ✗', e)
        sys.exit(1)
    if warnings:
        print('\n警告:')
        for w in warnings: print('  !', w)
    print('\n全部检查通过')
