// 公共工具: API 基址、fetch 封装、结果渲染
(function () {
    const stored = localStorage.getItem('fsm.apiBase') || '';

    function apiBase() {
        const el = document.getElementById('apiBase');
        if (el) {
            const v = el.value.trim().replace(/\/$/, '');
            localStorage.setItem('fsm.apiBase', v);
            return v;
        }
        return stored.replace(/\/$/, '');
    }

    // 回填输入框
    document.addEventListener('DOMContentLoaded', () => {
        const el = document.getElementById('apiBase');
        if (el) el.value = stored;
    });

    async function request(method, path, body) {
        const opt = {
            method,
            headers: { 'Content-Type': 'application/json' }
        };
        if (body !== undefined) opt.body = JSON.stringify(body);
        const resp = await fetch(apiBase() + path, opt);
        let data = null;
        try { data = await resp.json(); } catch (e) { /* 非 JSON */ }
        return { ok: resp.ok, status: resp.status, data };
    }

    function showResult(el, ok, payload) {
        el.classList.add('show');
        el.className = 'result show ' + (ok ? 'ok' : 'err');
        el.textContent = typeof payload === 'string' ? payload : JSON.stringify(payload, null, 2);
    }

    function showInfo(el, payload) {
        el.classList.add('show');
        el.className = 'result show info';
        el.textContent = typeof payload === 'string' ? payload : JSON.stringify(payload, null, 2);
    }

    function esc(s) {
        return String(s ?? '').replace(/[&<>"']/g, c =>
            ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
    }

    window.FSM = { request, showResult, showInfo, esc, apiBase };
})();
