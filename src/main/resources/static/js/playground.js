// 运行测试演示逻辑
const SAMPLE_PAYLOAD = { channel: 'WECHAT', source: 'qrcode' };

function val(id) { return document.getElementById(id).value.trim(); }

async function setup() {
    const flowCode = val('flowCode');
    const instanceId = val('instanceId');
    const el = document.getElementById('setupResult');
    // 1. 发布示例 v1(与配置台一致的合法定义)
    const publishBody = {
        flowCode, publishedBy: 'playground', remark: '演示 v1',
        states: [
            { stateCode: 'NEW', stateName: '新线索', stateType: 'INITIAL' },
            { stateCode: 'FOLLOWING', stateName: '跟进中', stateType: 'INTERMEDIATE' },
            { stateCode: 'WON', stateName: '已成交', stateType: 'TERMINAL' },
            { stateCode: 'LOST', stateName: '已流失', stateType: 'TERMINAL' }
        ],
        transitions: [
            { sourceState: 'NEW', eventCode: 'ADD_FRIEND', targetState: 'FOLLOWING' },
            { sourceState: 'FOLLOWING', eventCode: 'FOLLOW_UP', targetState: 'FOLLOWING' },
            { sourceState: 'FOLLOWING', eventCode: 'CONVERT_DEAL', targetState: 'WON' },
            { sourceState: 'FOLLOWING', eventCode: 'DELETE_FRIEND', targetState: 'LOST' }
        ]
    };
    const pub = await FSM.request('POST', '/api/flows/versions', publishBody);
    if (!pub.ok) { FSM.showResult(el, false, pub.data?.error || pub.data); return; }

    // 2. 创建实例
    const cr = await FSM.request('POST', '/api/instances', {
        instanceId, flowCode, bizType: 'LEAD'
    });
    if (!cr.ok) { FSM.showResult(el, false, cr.data?.error || cr.data); return; }
    FSM.showResult(el, true, { published: pub.data.data, instance: cr.data.data });
    await refreshAll();
}

async function triggerEvent() {
    const instanceId = val('instanceId');
    const body = {
        eventId: val('eventId'),
        eventCode: val('eventCode'),
        eventTime: val('eventTime'),
        payload: SAMPLE_PAYLOAD
    };
    const r = await FSM.request('POST', `/api/instances/${encodeURIComponent(instanceId)}/events`, body);
    const el = document.getElementById('triggerResult');
    if (!r.ok) { FSM.showResult(el, false, r.data?.error || r.data); return; }
    FSM.showResult(el, r.data.data.accepted, r.data.data);
    await refreshAll();
}

async function replayLast() {
    // 不改 eventId, 原样再发一次
    return triggerEvent();
}

async function postEvent(eventId, eventCode, eventTime) {
    const instanceId = val('instanceId');
    return FSM.request('POST', `/api/instances/${encodeURIComponent(instanceId)}/events`, {
        eventId, eventCode, eventTime, payload: SAMPLE_PAYLOAD
    });
}

async function runOutOfOrder() {
    const el = document.getElementById('triggerResult');
    const log = [];
    // 先确保在 FOLLOWING
    await postEvent('oo-add-1000', 'ADD_FRIEND', '2026-12-03T10:00:00');
    // 10:03 删好友(先到) -> LOST
    const del = await postEvent('oo-del-1003', 'DELETE_FRIEND', '2026-12-03T10:03:00');
    log.push({ step: '10:03 DELETE_FRIEND', result: del.data?.data });
    // 10:02 加好友(迟到) -> 应被 STALE_OUT_OF_ORDER 拦
    const late = await postEvent('oo-add-1002-late', 'ADD_FRIEND', '2026-12-03T10:02:00');
    log.push({ step: '10:02 ADD_FRIEND(迟到)', result: late.data?.data });

    const blocked = late.data?.data?.rejectReason === 'STALE_OUT_OF_ORDER';
    FSM.showResult(el, blocked, log);
    await refreshAll();
}

async function runTerminal() {
    const el = document.getElementById('triggerResult');
    const log = [];
    await postEvent('tm-add', 'ADD_FRIEND', '2026-12-03T09:00:00');
    const deal = await postEvent('tm-deal', 'CONVERT_DEAL', '2026-12-03T09:05:00');
    log.push({ step: '进入 WON 终态', result: deal.data?.data });
    const rollback = await postEvent('tm-rollback', 'FOLLOW_UP', '2026-12-03T09:30:00');
    log.push({ step: '终态后再推 FOLLOW_UP', result: rollback.data?.data });

    const blocked = rollback.data?.data?.rejectReason === 'TERMINAL_NO_ROLLBACK';
    FSM.showResult(el, blocked, log);
    await refreshAll();
}

async function loadInstance() {
    const r = await FSM.request('GET', `/api/instances/${encodeURIComponent(val('instanceId'))}`);
    const el = document.getElementById('instanceView');
    if (!r.ok) { FSM.showResult(el, false, r.data?.error || r.data); return; }
    const d = r.data.data;
    FSM.showInfo(el, {
        instanceId: d.id, currentState: d.currentState,
        lockVersion: d.lockVersion, lastEventTime: d.lastEventTime,
        flowVersionId: d.flowVersionId
    });
}

async function loadAudits() {
    const r = await FSM.request('GET', `/api/instances/${encodeURIComponent(val('instanceId'))}/audits`);
    const el = document.getElementById('auditView');
    if (!r.ok) { FSM.showResult(el, false, r.data?.error || r.data); return; }
    const rows = (r.data.data || []).map(a =>
        `<tr><td>${FSM.esc(a.eventCode)}</td><td>${FSM.esc(a.eventId)}</td>
         <td class="muted">${FSM.esc(a.eventTime)}</td>
         <td>${FSM.esc(a.fromState || '—')} → ${FSM.esc(a.toState || '—')}</td>
         <td><span class="tag ${FSM.esc(a.actionResult)}">${FSM.esc(a.actionResult)}</span></td>
         <td class="muted">${FSM.esc(a.rejectReason || '')}</td></tr>`).join('');
    el.classList.add('show');
    el.className = 'result show info';
    el.innerHTML = `<table><thead><tr><th>事件</th><th>事件ID</th><th>业务时间</th><th>状态变化</th><th>结果</th><th>原因</th></tr></thead>
        <tbody>${rows || '<tr><td colspan="6" class="muted">暂无记录</td></tr>'}</tbody></table>`;
}

async function loadOutbox() {
    const r = await FSM.request('GET', `/api/instances/${encodeURIComponent(val('instanceId'))}/outbox`);
    const el = document.getElementById('outboxView');
    if (!r.ok) { FSM.showResult(el, false, r.data?.error || r.data); return; }
    const rows = (r.data.data || []).map(o =>
        `<tr><td>${FSM.esc(o.eventCode)}</td><td>${FSM.esc(o.eventId)}</td>
         <td>${FSM.esc(o.fromState)} → ${FSM.esc(o.toState)}</td>
         <td>${o.processed ? '已处理' : '待投递'}</td></tr>`).join('');
    el.classList.add('show');
    el.className = 'result show info';
    el.innerHTML = `<table><thead><tr><th>事件</th><th>事件ID</th><th>状态变化</th><th>投递</th></tr></thead>
        <tbody>${rows || '<tr><td colspan="4" class="muted">暂无 Outbox（被拒事件不会产生）</td></tr>'}</tbody></table>`;
}

async function refreshAll() {
    await Promise.all([loadInstance(), loadAudits(), loadOutbox()]);
}
