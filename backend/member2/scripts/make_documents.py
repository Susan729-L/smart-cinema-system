"""Generate editable Word report, team handoff and personal presentation.
Optional dependencies: python -m pip install python-docx python-pptx
The Java application and packaging do not require these packages.
"""
from pathlib import Path
import json
from docx import Document
from docx.shared import Pt, Cm, RGBColor
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from pptx import Presentation
from pptx.util import Inches, Pt as PptPt
from pptx.dml.color import RGBColor as PptColor

ROOT=Path(__file__).resolve().parents[1]

def word(source, destination):
    doc=Document()
    section=doc.sections[0]
    section.top_margin=section.bottom_margin=Cm(2)
    normal=doc.styles['Normal']
    normal.font.name='Microsoft YaHei'
    normal.font.size=Pt(10.5)
    normal.element.rPr.rFonts.set(qn('w:eastAsia'),'Microsoft YaHei')
    normal.paragraph_format.space_after=Pt(7)
    normal.paragraph_format.line_spacing=1.3
    for heading in ['Title','Heading 1','Heading 2','Heading 3']:
        style=doc.styles[heading]
        style.font.name='Microsoft YaHei'
        style.element.rPr.rFonts.set(qn('w:eastAsia'),'Microsoft YaHei')
        style.font.color.rgb=RGBColor.from_string('163454')
    code=False
    for line in source.read_text(encoding='utf-8').splitlines():
        if line.startswith('```'):
            code=not code
            continue
        if not line.strip():continue
        if line.startswith('# '):doc.add_heading(line[2:],0)
        elif line.startswith('## '):doc.add_heading(line[3:],1)
        elif line.startswith('### '):doc.add_heading(line[4:],2)
        elif line.startswith('|'):
            # Keep handoff matrix readable as short paragraphs in Word.
            fields=[x.strip() for x in line.strip('|').split('|')]
            if all(set(x)<=set('-: ') for x in fields):continue
            p=doc.add_paragraph('  |  '.join(fields))
            p.paragraph_format.space_after=Pt(9)
        else:
            p=doc.add_paragraph(line.lstrip('> ').replace('**',''))
            if code:
                for r in p.runs:r.font.name='Consolas';r.font.size=Pt(9)
    footer=section.footer.paragraphs[0]
    footer.text='智慧影院 · 成员 2 · '
    fld=OxmlElement('w:fldSimple');fld.set(qn('w:instr'),'PAGE');footer._p.append(fld)
    doc.core_properties.author='成员2 卢钰钰'
    doc.save(destination)

def slides():
    summary=json.loads((ROOT/'evidence/junit-summary.json').read_text(encoding='utf-8'))
    smoke=json.loads((ROOT/'evidence/http-smoke.json').read_text(encoding='utf-8'))
    pages=[
        ('智慧影院：认证、测试与日志','软件架构课程大作业 · 成员 2 卢钰钰',[
            'Spring Security · JUnit · Logback',
            '交付：公共模块、认证服务、自动化测试、联调文档与运行证据',
            'Java 17 / Spring Boot 3.3.5 / Maven']),
        ('01  职责与架构边界','在主业务应用验证身份，在业务服务核对资源归属',[
            '认证服务：账号数据库 → BCrypt 校验 → 签发短期 JWT',
            '主业务服务：验证 Bearer JWT → 角色权限 → 真实订单 owner 校验',
            '独立检票应用：Shiro 鉴权，仅复用日志公共模块',
            '三模块：cinema-security / cinema-observability / auth-service']),
        ('02  Spring Security','角色校验和资源归属检查共同控制访问',[
            'USER：本人下单、支付、取消；身份来自 JWT sub',
            'ADMIN：管理和授权查看，不默认拥有代付权限',
            'JWT：签名 + issuer + audience + subject + exp 校验',
            '注册固定 USER；未知路径默认拒绝；401 与 403 语义明确',
            '密码仅保存 BCrypt 哈希；凭证响应 no-store']),
        ('03  JUnit：实际验证','本地验证与真实系统联调清楚区分',[
            f'最终本地测试：{summary["passed"]} 通过，{summary["skipped"]} 个真实业务测试跳过，0 失败',
            '覆盖：登录、注册、角色、归属、JWT、异常输入、CORS、日志',
            '订单夹具仅验证契约与安全连接，未证明真实数据库防超卖',
            'ExternalBusinessTest 供全组真实接口接好后运行',
            f'真实 JAR HTTP 冒烟：{len(smoke["checks"])} 项通过；证据在 evidence/']),
        ('04  Logback：关联与脱敏','traceId 关联请求，orderId 关联业务',[
            '统一字段：时间、级别、服务名、traceId、orderId、logger',
            '鉴权前设置 trace；401 / 403 同样可排查',
            '业务确认订单后写 MDC；finally 清理，防止线程复用污染',
            '不记录密码、Authorization、完整 token、请求体或查询串',
            '标准输出适配容器；RestClient 可透传 trace，MQ 需显式传播']),
        ('05  小组接入与演示','共享契约，逐步完成真实全链路验收',[
            '成员 1：登录/token/错误提示；成员 3：排期鉴权与治理',
            '成员 4：主库 owner 检查、事务状态转换、实际订单测试',
            '成员 5：Shiro 独立、日志复用、搜索范围隔离',
            '成员 6：数据库、密钥、路由、健康检查、多副本',
            '成员三兼容：73项测试与22项双JAR HTTP通过；治理平台待真实联调']),
        ('06  限制与后续验证','结论以实际环境记录为准',[
            '本地用 H2；MySQL、Redis、RabbitMQ 与 Shiro 待全组联调',
            '需补：200 并发抢 10 座位、真实支付/超时竞争、重复核销',
            'JWT 无即时吊销；后续可增加 tokenVersion / 黑名单',
            '真实系统截图由集成环境采集；不把夹具当作整体验收',
            '代码包内含可编辑报告、接口契约、原始测试与真实运行日志'])
    ]
    prs=Presentation();prs.slide_width=Inches(13.333);prs.slide_height=Inches(7.5)
    for i,(title,subtitle,bullets) in enumerate(pages):
        slide=prs.slides.add_slide(prs.slide_layouts[6])
        slide.background.fill.solid();slide.background.fill.fore_color.rgb=PptColor.from_string('F5F7FA')
        def box(x,y,w,h,text,size,color,bold=False):
            tf=slide.shapes.add_textbox(Inches(x),Inches(y),Inches(w),Inches(h)).text_frame
            tf.word_wrap=True
            p=tf.paragraphs[0];p.text=text
            p.font.name='Microsoft YaHei';p.font.size=PptPt(size);p.font.bold=bold;p.font.color.rgb=PptColor.from_string(color)
            return tf
        box(.65,.55,12,1,title,30,'163454',True)
        box(.7,1.55,12,.65,subtitle,17,'4C657C')
        for j,line in enumerate(bullets):box(.85,2.5+j*.7,11.8,.65,'• '+line,19,'20364A')
        box(.7,7,11,.25,'软件架构课程大作业  /  成员 2  /  2026-11-30 · v1.2.0',10,'63798B')
        box(12,7,.5,.25,f'{i+1:02}',10,'63798B')
    prs.core_properties.author='成员2 卢钰钰'
    prs.save(ROOT/'docs/member2-presentation.pptx')

if __name__=='__main__':
    word(ROOT/'docs/MEMBER2-REPORT.md',ROOT/'docs/member2-report.docx')
    word(ROOT/'docs/TEAM-HANDOFF.md',ROOT/'docs/team-handoff.docx')
    slides()
    print('Generated editable Word report, Word handoff and 7-slide personal presentation')
