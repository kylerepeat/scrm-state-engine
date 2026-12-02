// 流程配置台逻辑
const SAMPLE = {
    states: [
        { stateCode: 'NEW', stateName: '新线索', stateType: 'INITIAL' },
        { stateCode: 'FOLLOWING', stateName: '跟进中', stateType: 'INTERMEDIATE' },
        { stateCode: 'WON', stateName: '已成交', stateType: 'TERMINAL' },
        { stateCode: 'LOST', stateName: '已流失', stateType: 'TERMINAL' }
    ],
    transitions: [
        { sourceState: 'NEW', eventCode: 'ADD_FRIEND', targetState: 'FOLLOWING', conditionExpr: '' },
        { sourceState: 'FOLLOWING', eventCode: 'FOLLOW_UP', targetState: 'FOLLOWING', conditionExpr: '' },
        { sourceState: 'FOLLOWING', eventCode: 'CONVERT_DEAL', targetState: 'WON', conditionExpr: '' },
        { sourceState: 'FOLLOWING', eventCode: 'DELETE_FRIEND', targetState: 'LOST', conditionExpr: '' }
    ]
};

function stateRow(s = {}) {
    return `<tr>
        <td><input class="s-code" value="${FSM.esc(s.stateCode || '')}"></td>
        <td><input class="s-name" value="${FSM.esc(s.stateName || '')}"></td>
        <td><select class="s-type">
            <option value="INITIAL" ${s.stateType === 'INITIAL' ? 'selected' : ''}>INITIAL 初始态</option>
            <option value="INTERMEDIATE" ${(!s.stateType || s.stateType === 'INTERMEDIATE') ? 'selected' : ''}>INTERMEDIATE 中间态</option>
            <option value="TERMINAL" ${s.stateType === 'TERMINAL' ? 'selected' : ''}>TERMINAL 终态</option>
        </select></td>
        <td><button class="danger small" onclick="this.closest('tr').remove()">删除</button></td>
    </tr>`;
}

function edgeRow(e = {}) {
    return `<tr>
        <td><input class="e-source" value="${FSM.esc(e.sourceState || '')}"></td>
        <td><input class="e-event" value="${FSM.esc(e.eventCode || '')}"></td>
        <td><input class="e-target" value="${FSM.esc(e.targetState || '')}"></td>
        <td><input class="e-cond" placeholder="如 channel == 'WECHAT'" value="${FSM.esc(e.conditionExpr || '')}"></td>
        <td><button class="danger small" onclick="this.closest('tr').remove()">删除</button></td>
    </tr>`;
}

function addState(s) {
    document.querySelector('#stateTable tbody').insertAdjacentHTML('beforeend', stateRow(s));
}
function addEdge(e) {
    document.querySelector('#edgeTable tbody').insertAdjacentHTML('beforeend', edgeRow(e));
}

function loadSample() {
    document.querySelector('#stateTable tbody').innerHTML = SAMPLE.states.map(stateRow).join('');
    document.querySelector('#edgeTable tbody').innerHTML = SAMPLE.transitions.map(edgeRow).join('');
}

function collect() {
    const states = [...document.querySelectorAll('#stateTable tbody tr')].map(tr => ({
        stateCode: tr.querySelector('.s-code').value.trim(),
        stateName: tr.querySelector('.s-name').value.trim(),
        stateType: tr.querySelector('.s-type').value
    }));
    const transitions = [...document.querySelectorAll('#edgeTable tbody tr')].map(tr => ({
        sourceState: tr.querySelector('.e-source').value.trim(),
        eventCode: tr.querySelector('.e-event').value.trim(),
        targetState: tr.querySelector('.e-target').value.trim(),
        conditionExpr: tr.querySelector('.e-cond').value.trim()
    }));
    return {
        flowCode: document.getElementById('flowCode').value.trim(),
        publishedBy: 'web-console',
        remark: document.getElementById('remark').value.trim(),
        states,
        transitions
    };
}

async function dryValidate() {
    const r = await FSM.request('POST', '/api/flows/validate', collect());
    const el = document.getElementById('publishResult');
    if (r.ok && r.data.data.valid) {
        FSM.showResult(el, true, '✅ 静态校验通过，未发现问题（未落库）');
    } else {
        FSM.showResult(el, false, r.data?.data?.errors || r.data?.error || r.data);
    }
}

async function publish() {
    const r = await FSM.request('POST', '/api/flows/versions', collect());
    const el = document.getElementById('publishResult');
    if (r.ok) {
        FSM.showResult(el, true, r.data);
        loadVersions();
    } else {
        FSM.showResult(el, false, r.data?.error || r.data);
    }
}

async function loadVersions() {
    const code = document.getElementById('flowCode').value.trim();
    const r = await FSM.request('GET', `/api/flows/${encodeURIComponent(code)}/versions`);
    const el = document.getElementById('versionList');
    if (!r.ok) { FSM.showResult(el, false, r.data?.error || r.data); return; }
    const versions = r.data.data || [];
    if (!versions.length) { FSM.showInfo(el, '该流程暂无已发布版本'); return; }
    const html = ['<table><thead><tr><th>版本</th><th>状态</th><th>发布时间</th><th>备注</th></tr></thead><tbody>'];
    versions.forEach(v => html.push(
        `<tr><td><b>v${v.version}</b></td><td>${FSM.esc(v.status)}</td>
         <td class="muted">${FSM.esc(v.publishedAt)}</td><td>${FSM.esc(v.remark || '')}</td></tr>`));
    html.push('</tbody></table>');
    el.classList.add('show');
    el.className = 'result show info';
    el.innerHTML = html.join('');
}

async function loadDetail() {
    const code = document.getElementById('flowCode').value.trim();
    const v = document.getElementById('detailVersion').value;
    const r = await FSM.request('GET', `/api/flows/${encodeURIComponent(code)}/versions/${v}`);
    const el = document.getElementById('detailResult');
    if (!r.ok) { FSM.showResult(el, false, r.data?.error || r.data); return; }
    const d = r.data.data;
    const stateHtml = d.states.map(s =>
        `<span class="tag ${s.stateType}">${FSM.esc(s.stateCode)} · ${s.stateType}</span>`).join(' ');
    const edgeRows = d.transitions.map(t =>
        `<tr><td>${FSM.esc(t.sourceState)}</td><td>${FSM.esc(t.eventCode)}</td>
         <td>${FSM.esc(t.targetState)}</td><td class="muted">${FSM.esc(t.conditionExpr || '—')}</td></tr>`).join('');
    el.classList.add('show');
    el.className = 'result show info';
    el.innerHTML = `<div style="margin-bottom:10px">${stateHtml}</div>
        <table><thead><tr><th>源状态</th><th>事件</th><th>目标</th><th>条件</th></tr></thead>
        <tbody>${edgeRows}</tbody></table>`;
}

// 初始化: 默认载入示例
loadSample();
