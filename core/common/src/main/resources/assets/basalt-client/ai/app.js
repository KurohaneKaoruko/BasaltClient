(() => {
  'use strict';

  const token = document.querySelector('meta[name="basalt-token"]').content;
  history.replaceState(null, '', location.pathname + location.hash);

  const $ = (id) => document.getElementById(id);
  const state = {
    data: null, online: false, loadedConfig: false, configDirty: false, polling: false,
    authExpired: false, pending: new Set(), rendered: new Map(), revision: 0, toastTimer: null, refreshQueued: false,
    messages: new Map(), unreadIds: new Set(), unread: 0, scrollToLatest: false, consentEndpoint: null, requestedConsentEndpoint: null,
    consentQueued: false, editingModelId: '', switchingModel: false, autonomous: true, apiScopeDirty: false, apiScopeDraft: null,
    apiScopeFieldSignature: '', gameTokenRequest: 0
  };
  const statusPath = '/api/status';
  // Request identity templates, not the vendors' authentication or transport protocols.
  const clientPresets = {
    basalt: { profile: 'basalt-client', ua: 'BasaltClient/1.0 (+https://github.com/kurohanekaoruko/BasaltClient)', title: 'Basalt Client', referer: 'https://github.com/kurohanekaoruko/BasaltClient' },
    opencode: { profile: 'opencode', ua: 'opencode/1.19.6', title: 'OpenCode', referer: 'https://opencode.ai' },
    codex: { profile: 'codex', ua: 'codex_cli_rs/0.172.0', title: 'Codex', referer: 'https://openai.com/codex' },
    'claude-code': { profile: 'claude-code', ua: 'claude-cli/2.1.332 (external, cli)', title: 'Claude Code', referer: 'https://claude.ai/code' }
  };

  function detectClientPreset() {
    const preset = Object.entries(clientPresets).find(([, fields]) =>
      Object.entries(fields).every(([id, value]) => $(id).value === value)
      && $('extraHeaderName').value === '' && $('extraHeaderValue').value === '');
    $('clientPreset').value = preset?.[0] || 'custom';
  }

  function applyClientPreset() {
    const preset = clientPresets[$('clientPreset').value];
    if (!preset) return;
    Object.entries(preset).forEach(([id, value]) => { $(id).value = value; });
    $('extraHeaderName').value = '';
    $('extraHeaderValue').value = '';
    state.configDirty = true;
    $('configDirty').textContent = '预设已填入，应用后生效';
    showFeedback('configFeedback', '');
  }
  const actionLabels = {
    observe: ['观察世界', '只读取当前状态，不会改变游戏。'],
    look: ['调整视角', '有限转动游戏视角。'],
    move: ['短距离移动', '控制角色短时间移动。'],
    jump: ['单步移动', '向前或横向移动一个受限短步。'],
    navigate: ['安全寻路', '沿已加载且通过安全检查的地面行走，并在目标附近停止。'],
    wait: ['等待片刻', '等待指定时间后重新观察。'],
    mine: ['挖掘方块', '挖掘准星指向的指定方块。'],
    collect: ['靠近掉落物', '朝附近掉落物移动并尝试拾取。'],
    place: ['放置方块', '使用当前主手物品放置指定方块。'],
    inventory_move: ['整理背包', '将物品移至普通背包中的空槽位。'],
    select_hotbar: ['选择快捷栏', '切换到指定的快捷栏槽位。'],
    craft: ['合成物品', '使用已解锁的背包 2x2 配方合成一次。'],
    attack: ['攻击敌对生物', '对准星指向的敌对生物发起一次攻击。'],
    eat: ['食用当前食物', '使用当前主手的普通食物。']
  };
  const stateLabels = {
    planning: '正在规划', replanning: '重新观察', awaiting_confirmation: '等待确认',
    awaiting_game: '等待游戏就绪', running: '执行中', queued: '排队中', completed_unverified: '本轮结束',
    steering: '应用最新指导', paused: '已暂停', script_scanning: '本地观察中', completed: '已结束',
    failed: '任务失败', cancelled: '已取消', rejected: '已拒绝'
  };
  const terminalStates = new Set(['completed', 'completed_unverified', 'failed', 'cancelled', 'rejected']);
  const executionResults = {
    executed_unverified: '动作已执行，将重新观察', reached_item_unverified: '已靠近掉落物，将检查拾取结果',
    observed_after_action: '已读取动作后的世界状态', interrupted_by_guidance: '已按新指导中断',
    interrupted_by_message: '已按新消息中断并重新规划',
    interrupted_by_pause: '已暂停并释放动作', running: '执行中'
  };

  function setText(id, value) {
    const node = $(id);
    if (node) node.textContent = value == null || value === '' ? '—' : String(value);
  }

  function formatNumber(value, digits = 2) {
    const number = Number(value);
    return Number.isFinite(number) ? number.toFixed(digits).replace(/\.0+$/, '').replace(/(\.\d*?)0+$/, '$1') : '—';
  }

  function formatTime(value) {
    const date = new Date(value);
    return Number.isFinite(date.getTime())
      ? new Intl.DateTimeFormat('zh-CN', { hour: '2-digit', minute: '2-digit', second: '2-digit' }).format(date)
      : '';
  }

  function normalizeApiAccess(data) {
    const access = data?.apiAccess && typeof data.apiAccess === 'object' ? data.apiAccess : {};
    const scope = access.scope === 'all' ? 'all' : 'limited';
    const fields = Array.isArray(access.fields)
      ? access.fields.filter((field) => typeof field === 'string' && field.trim()).slice(0, 40)
      : [];
    return {
      scope,
      fields,
      fieldKeys: Array.isArray(access.fieldKeys) ? access.fieldKeys.filter((field) => typeof field === 'string') : [],
      availableFieldKeys: Array.isArray(access.availableFieldKeys) ? access.availableFieldKeys.filter((field) => typeof field === 'string') : [],
      availableFieldLabels: Array.isArray(access.availableFieldLabels) ? access.availableFieldLabels.filter((field) => typeof field === 'string') : [],
      apiBase: typeof access.apiBase === 'string' && access.apiBase.trim() ? access.apiBase : '/api',
      tokenAvailable: access.tokenAvailable === true,
      reported: Object.keys(access).length > 0
    };
  }

  function updateApiScopeControls(access) {
    const draft = state.apiScopeDraft || { scope: access.scope, fields: access.fieldKeys };
    document.querySelectorAll('input[name="apiScope"]').forEach((input) => {
      input.checked = input.value === draft.scope;
      input.disabled = state.pending.has('api-scope');
    });
    const options = $('apiScopeFieldOptions');
    const fieldset = $('apiScopeFields');
    const allScope = draft.scope === 'all';
    fieldset.hidden = allScope;
    fieldset.disabled = allScope || state.pending.has('api-scope');
    options.querySelectorAll('input[name="apiScopeField"]').forEach((input) => {
      input.checked = draft.fields.includes(input.value);
      input.disabled = fieldset.disabled;
    });
    const dirty = state.apiScopeDirty;
    const pending = state.pending.has('api-scope');
    $('apiAccessForm').setAttribute('aria-busy', String(pending));
    $('saveApiAccess').disabled = pending || !dirty || !state.online;
    $('apiAccessDirty').className = pending ? 'pending' : dirty ? 'dirty' : '';
    $('apiAccessDirty').textContent = pending ? '正在保存权限…' : dirty ? '有未保存的权限修改' : '权限已同步';
  }

  function renderApiAccess(data) {
    const access = normalizeApiAccess(data);
    const stateTag = $('apiAccessState');
    stateTag.className = `state-tag ${access.scope === 'all' ? 'warning' : 'good'}`;
    stateTag.textContent = access.scope === 'all' ? '完全读取' : '受限读取';
    if (!state.apiScopeDirty && !state.pending.has('api-scope')) {
      state.apiScopeDraft = { scope: access.scope, fields: [...access.fieldKeys] };
    }
    const fieldSignature = JSON.stringify([access.availableFieldKeys, access.availableFieldLabels]);
    if (state.apiScopeFieldSignature !== fieldSignature) {
      state.apiScopeFieldSignature = fieldSignature;
      const options = $('apiScopeFieldOptions');
      options.replaceChildren();
      access.availableFieldKeys.forEach((key, index) => {
        const label = document.createElement('label');
        label.className = 'api-field-option';
        const input = document.createElement('input');
        input.type = 'checkbox';
        input.name = 'apiScopeField';
        input.value = key;
        const text = document.createElement('span');
        text.textContent = access.availableFieldLabels[index] || key;
        label.append(input, text);
        options.append(label);
      });
    }
    updateApiScopeControls(access);
    setText('apiAccessBase', `${location.origin}/api/game`);
    setText('apiAccessToken', access.tokenAvailable ? '仅在主动点击后交付' : '未提供');
    const list = $('apiAccessFields');
    list.replaceChildren();
    if (!access.reported) {
      const item = document.createElement('li');
      item.textContent = '服务未报告字段明细（兼容旧服务）';
      list.append(item);
      return;
    }
    if (!access.fields.length) {
      const item = document.createElement('li');
      item.textContent = '服务未报告可读字段';
      list.append(item);
      return;
    }
    access.fields.forEach((field) => {
      const item = document.createElement('li');
      item.textContent = field;
      list.append(item);
    });
  }

  async function api(path, options = {}) {
    try {
      const response = await fetch(path, {
        ...options,
        headers: {
          ...(options.body ? { 'Content-Type': 'application/json' } : {}),
          Authorization: `Bearer ${token}`,
          'X-Basalt-CSRF': token,
          ...options.headers
        }
      });
      const text = await response.text();
      let result;
      try { result = text ? JSON.parse(text) : {}; }
      catch {
        const error = new Error(`服务返回了无法解析的响应 (${response.status})`);
        error.status = response.status;
        error.authExpired = response.status === 401 || response.status === 403;
        throw error;
      }
      if (response.status === 401 || response.status === 403) {
        const error = new Error('连接凭据已过期或请求被拒绝，请刷新页面重新连接。');
        error.authExpired = true;
        error.status = response.status;
        throw error;
      }
      if (!response.ok || result.ok === false) {
        const error = new Error(result.error || `请求失败 (${response.status})`);
        error.status = response.status;
        throw error;
      }
      return result;
    } catch (error) {
      if (error.name === 'AbortError') throw new Error('请求已取消。');
      if (error instanceof TypeError) throw new Error('无法连接本地服务，请确认 Minecraft 正在运行且所选账号会话已启动。');
      throw error;
    }
  }

  function setToast(message, isError = false) {
    $('toastText').textContent = message;
    $('toast').classList.toggle('error', isError);
    $('toast').hidden = false;
    window.clearTimeout(state.toastTimer);
    state.toastTimer = window.setTimeout(() => { $('toast').hidden = true; }, 4200);
  }

  function showFeedback(id, message, isSuccess = false) {
    const node = $(id);
    node.textContent = message;
    node.classList.toggle('success', isSuccess);
    node.hidden = !message;
  }

  function syncFailure(error) {
    state.online = false;
    state.authExpired = error.authExpired === true;
    hideGameApiToken();
    updateApiScopeControls(normalizeApiAccess(state.data));
    $('connectionBanner').hidden = false;
    $('connectionError').textContent = state.authExpired ? '需要刷新连接' : '与游戏的连接已断开';
    $('connectionErrorHint').textContent = error.message;
    $('reconnect').textContent = state.authExpired ? '刷新页面' : '重新连接';
    $('serviceStatus').classList.add('offline');
    $('serviceStatus').querySelector('span:last-child').textContent = '服务离线';
    $('serviceStatus').querySelector('.status-dot').className = 'status-dot error';
    $('submitTask').disabled = true;
    $('queueMessage').disabled = true;
    $('confirmTask').disabled = true;
    $('pauseTask').disabled = true;
    $('startScript').disabled = true;
    $('pauseScript').disabled = true;
    $('reloadScriptCatalog').disabled = true;
    $('snapshotDot').className = 'status-dot error';
    setText('lastUpdated', '连接已断开');
  }

  function renderServiceStatus(data) {
    const service = $('serviceStatus');
    const dot = service.querySelector('.status-dot');
    const label = service.querySelector('span:last-child');
    const connection = data.connection || 'no_world';
    service.classList.remove('offline');
    if (connection === 'no_world') {
      dot.className = 'status-dot warning';
      label.textContent = '服务已连接';
      $('worldBadge').innerHTML = '<span class="status-dot warning"></span>等待世界';
      $('worldMode').textContent = '未进入游戏';
    } else if (connection === 'singleplayer') {
      dot.className = 'status-dot good';
      label.textContent = '游戏已连接';
      $('worldBadge').innerHTML = '<span class="status-dot good"></span>单人世界';
      $('worldMode').textContent = '单人游戏';
      if (data.controlTarget === 'ai_player') {
        label.textContent = foregroundTarget(data) ? '当前账号已连接' : '独立会话已连接';
        $('worldMode').textContent = data.actorMessage || (foregroundTarget(data) ? '所选当前账号' : '所选独立会话');
      }
    } else if (data.controlTarget === 'ai_player') {
      dot.className = 'status-dot good';
      label.textContent = foregroundTarget(data) ? '当前账号已连接' : '独立会话已连接';
      $('worldBadge').innerHTML = '<span class="status-dot good"></span>多人世界';
      $('worldMode').textContent = data.actorMessage || (foregroundTarget(data) ? '所选当前账号' : '所选独立会话');
    } else {
      dot.className = 'status-dot warning';
      label.textContent = '多人观察模式';
      $('worldBadge').innerHTML = '<span class="status-dot warning"></span>多人观察';
      $('worldMode').textContent = '仅观察';
    }
  }

  function foregroundTarget(data) {
    // Legacy AIControl services do not report foreground, but still control the current account.
    return data?.foreground === true || !!data && data.controlTarget !== 'ai_player';
  }

  function accountControlNotice(data) {
    const name = data.actorName || data.sessionId || '所选账号';
    return foregroundTarget(data)
      ? `执行账号：${name} · 当前账号在前台，启动任务会接管它的移动、视角和背包；需要人工操作时请先暂停或停止。`
      : `执行会话：${name} · 此会话独立行动，使用自己的角色与背包，不接管其他账号；切换前后台不会移交任务。`;
  }

  function renderControlTarget(data) {
    const foreground = foregroundTarget(data);
    setText('workspaceTitle', '所选账号任务工作台');
    setText('workspaceDescription', accountControlNotice(data));
    setText('scriptAccountWarning', accountControlNotice(data));
    setText('controlNoteTitle', foreground ? '启动后会接管所选当前账号' : '所选会话独立行动');
    setText('controlNoteBody', foreground
      ? '任务会操作你当前看到的所选账号，不会另外创建一个角色。暂停或急停仅停止本会话的动作；需要人工操作时请先暂停或停止。'
      : '任务只操作所选会话自己的移动、视角和背包。暂停与急停仅影响该会话；把它切到前台时，任务仍属于同一个账号。');
    setText('connectionErrorHint', '请保持 Minecraft 和所选账号会话连接。');
    setText('executionBoundary', `${foreground ? '所选当前账号在前台，任务会接管此账号。' : '所选会话使用自己的角色与背包，不会接管其他账号。'}前后台状态不会改变任务归属或脚本可用性。模型自主任务最多 100 步；固定脚本按各自预算工作。自动搜矿需明确选择矿物和基地；各脚本的具体权限以目录说明为准。暂停停止当前动作，继续时重新观察；重启不会自动恢复任务。`);
    const confirmationHint = $('confirmationArea')?.querySelector('small');
    if (confirmationHint) confirmationHint.textContent = foreground
      ? '动作将由所选当前账号执行，会改变你正在看的角色；世界暂停时等待游戏继续。'
      : '动作由所选独立会话执行；世界本身暂停时会等待游戏继续运行。';
    const settingsSteps = document.querySelector('.settings-steps');
    if (settingsSteps) settingsSteps.textContent = '此面板的观察、任务与控制状态都对应所选账号。无需模型的固定工作在脚本任务页启动；模型任务通过对话发送。只把令牌交给明确启动的 Agent；外部控制租约是否可用，以当前服务返回的能力与安全检查为准。';
  }

  function renderSnapshot(rawSnapshot) {
    let snapshot = rawSnapshot;
    if (typeof rawSnapshot === 'string') {
      try { snapshot = JSON.parse(rawSnapshot); } catch { snapshot = {}; }
    }
    snapshot = snapshot && typeof snapshot === 'object' ? snapshot : {};
    const available = snapshot.available === true;
    $('snapshotDot').className = available ? 'status-dot good' : 'status-dot warning';
    if (!available) {
      setText('dimension', '尚未进入世界');
      ['coordX', 'coordY', 'coordZ', 'health', 'food', 'crosshairBlock', 'crosshairPosition', 'sceneCoordinates'].forEach((id) => setText(id, '—'));
      $('healthMeter').value = 0;
      $('foodMeter').value = 0;
      setText('itemCount', '—');
      setText('enemyCount', '—');
      renderSnapshotLists([], [], [], []);
      return;
    }
    const dimension = String(snapshot.dimension || '未知维度').replace(/^minecraft:/, '').replaceAll('_', ' ');
    setText('dimension', dimension);
    const x = formatNumber(snapshot.x), y = formatNumber(snapshot.y), z = formatNumber(snapshot.z);
    setText('coordX', x); setText('coordY', y); setText('coordZ', z);
    setText('sceneCoordinates', `X ${x}   Y ${y}   Z ${z}`);
    setText('health', `${formatNumber(snapshot.health, 1)} / 20`);
    setText('food', `${formatNumber(snapshot.food, 0)} / 20`);
    $('healthMeter').value = Math.max(0, Math.min(20, Number(snapshot.health) || 0));
    $('foodMeter').value = Math.max(0, Math.min(20, Number(snapshot.food) || 0));
    setText('crosshairBlock', snapshot.crosshairBlock === 'none' ? '无方块目标' : snapshot.crosshairBlock || '暂无目标');
    const position = snapshot.crosshairBlockPosition;
    setText('crosshairPosition', position ? `${position.x}, ${position.y}, ${position.z}` : '—');
    setText('itemCount', Array.isArray(snapshot.nearbyItems) ? snapshot.nearbyItems.length : 0);
    setText('enemyCount', Array.isArray(snapshot.nearbyEnemies) ? snapshot.nearbyEnemies.length : 0);
    renderSnapshotLists(snapshot.hotbar, snapshot.inventory, snapshot.nearbyEnemies, snapshot.nearbyItems);
  }

  function renderSnapshotLists(hotbar = [], inventory = [], enemies = [], items = []) {
    const stacks = [...(Array.isArray(hotbar) ? hotbar : []), ...(Array.isArray(inventory) ? inventory : [])];
    const nearby = [
      ...(Array.isArray(items) ? items.map((item) => ({ ...item, kind: '掉落物', label: item.item, amount: item.count })) : []),
      ...(Array.isArray(enemies) ? enemies.map((enemy) => ({ ...enemy, kind: '敌对生物', label: enemy.type, amount: `${formatNumber(enemy.health, 1)} HP` })) : [])
    ];
    setText('snapshotItemCount', `${stacks.length} 格物品 · ${nearby.length} 个目标`);
    const renderRows = (id, values, emptyText, describe) => {
      const list = $(id);
      list.replaceChildren();
      if (!values.length) {
        const empty = document.createElement('li');
        empty.className = 'snapshot-empty';
        empty.textContent = emptyText;
        list.append(empty);
        return;
      }
      values.forEach((item) => {
        const row = document.createElement('li');
        const label = document.createElement('span');
        const detail = document.createElement('span');
        label.textContent = describe(item);
        detail.textContent = `${item.kind || `槽位 ${item.slot ?? ''}`} · ${item.amount ?? item.count ?? ''}`;
        row.append(label, detail);
        list.append(row);
      });
    };
    renderRows('snapshotItems', stacks, '背包为空', (item) => item.item || '未知物品');
    renderRows('snapshotNearby', nearby, '附近没有目标', (item) => `${item.kind}: ${item.label || '未知'}`);
  }

  function renderModelList(data) {
    const list = $('modelList');
    const models = Array.isArray(data.models) ? data.models : [];
    setText('modelCount', `${models.length} 个模型`);
    list.replaceChildren();
    if (!models.length) {
      const empty = document.createElement('div');
      empty.className = 'model-list-empty';
      const icon = document.createElement('span');
      icon.className = 'empty-model-icon';
      icon.textContent = '+';
      const title = document.createElement('h3');
      title.textContent = '还没有模型';
      const copy = document.createElement('p');
      copy.textContent = '点击右上角“添加模型”开始配置。';
      empty.append(icon, title, copy);
      list.append(empty);
      return;
    }
    const activeId = data.activeModelId || '';
    for (const model of models) {
      const card = document.createElement('article');
      card.className = `model-card${model.id === activeId ? ' active' : ''}`;
      const head = document.createElement('div');
      head.className = 'model-card-head';
      const identity = document.createElement('div');
      identity.className = 'model-card-identity';
      const orb = document.createElement('span');
      orb.className = `model-card-orb${model.configured ? ' configured' : ''}`;
      const title = document.createElement('h3');
      title.textContent = model.name || '未命名模型';
      identity.append(orb, title);
      const status = document.createElement('span');
      status.className = `model-card-status ${model.id === activeId ? 'current' : model.configured ? 'ready' : 'empty'}`;
      status.textContent = model.id === activeId ? '当前使用' : model.configured ? '已配置' : '待配置';
      const edit = document.createElement('button');
      edit.className = 'button quiet small model-edit';
      edit.type = 'button';
      edit.dataset.modelEdit = model.id;
      edit.textContent = '编辑';
      head.append(identity, status, edit);
      const meta = document.createElement('div');
      meta.className = 'model-card-meta';
      const modelId = document.createElement('span');
      modelId.className = 'model-card-model mono';
      modelId.textContent = model.model || '未指定模型';
      const endpoint = document.createElement('span');
      endpoint.className = 'model-card-endpoint mono';
      endpoint.textContent = model.endpoint || '未填写 API 地址';
      meta.append(modelId, endpoint);
      const foot = document.createElement('div');
      foot.className = 'model-card-foot';
      const key = document.createElement('span');
      key.className = 'model-card-key';
      key.textContent = model.configured ? 'API 密钥已配置' : '需要 API 密钥';
      const hint = document.createElement('span');
      hint.textContent = model.id === activeId ? '请求将使用此连接' : '点击编辑或设为当前';
      foot.append(key, hint);
      card.append(head, meta, foot);
      list.append(card);
    }
  }

  function renderConfiguration(data) {
    const configured = data.configured === true;
    const models = Array.isArray(data.models) ? data.models : [];
    renderModelList(data);
    const refreshModelList = (id) => {
      const select = $('composerModelSelect');
      const placeholder = document.createElement('option');
      placeholder.value = '';
      placeholder.textContent = models.length ? '选择模型…' : '添加模型…';
      select.replaceChildren(placeholder);
      for (const model of models) {
        const option = document.createElement('option');
        option.value = model.id;
        option.textContent = `${model.name} · ${model.model}${model.configured ? '' : '（未配置密钥）'}`;
        select.append(option);
      }
      select.value = id || '';
      $('removeModel').hidden = !state.editingModelId;
    };
    $('configState').className = `state-tag ${configured ? 'good' : 'neutral'}`;
    $('configState').textContent = configured ? '已配置' : '未配置';
    $('modelState').className = `state-tag ${configured ? 'good' : 'neutral'}`;
    $('modelState').textContent = configured ? '已配置' : '未配置';
    $('navConfigDot').classList.toggle('good', configured);
    $('navConfigDot').setAttribute('aria-label', configured ? '模型已配置' : '尚未配置');
    $('setupPrompt').hidden = configured || data.executionMode === 'script';
    setText('activeModel', configured ? (data.model || '模型名称未设置') : '连接你的模型');
    setText('activeEndpoint', configured ? data.endpoint : '兼容 OpenAI API');
    $('modelHint').textContent = configured ? '配置已应用。提交观察任务可测试真实模型连通性。' : '配置完成后即可提交第一个任务。';
    $('keyState').textContent = configured ? '已配置 · 不可读取' : '尚未配置';
    if (!state.loadedConfig && !state.configDirty && data.endpoint) {
      state.editingModelId = data.activeModelId || '';
      $('modelName').value = models.find((entry) => entry.id === state.editingModelId)?.name || data.model || '新模型';
      $('endpoint').value = data.endpoint;
      $('model').value = data.model || '';
      $('protocol').value = data.protocol || 'chat_completions';
      $('profile').value = data.profile || '';
      $('ua').value = data.userAgent || '';
      $('title').value = data.xTitle || '';
      $('referer').value = data.httpReferer || '';
      $('extraHeaderName').value = data.extraHeaderName || '';
      $('extraHeaderValue').value = data.extraHeaderValue || '';
      detectClientPreset();
    }
    refreshModelList(state.configDirty ? state.editingModelId : (data.activeModelId || state.editingModelId));
    state.loadedConfig = true;
    $('submitTask').disabled = state.pending.has('submit') || !configured || !state.online || data.executionMode === 'script';
    $('queueMessage').disabled = $('submitTask').disabled;
    $('submitTask').title = data.executionMode === 'script' ? '脚本模式不解析消息；请在脚本页显式切换到 LLM 模式' : configured ? '发送消息（Enter）' : '请先配置模型连接';
  }

  async function selectModel(id) {
    if (!id || state.switchingModel) return;
    if (state.configDirty && !window.confirm('切换模型会放弃尚未保存的编辑，继续吗？')) {
      renderConfiguration(state.data);
      return;
    }
    state.switchingModel = true;
    try {
      const result = await api('/api/models/select', { method: 'POST', body: JSON.stringify({ id }) });
      state.loadedConfig = false;
      state.configDirty = false;
      state.editingModelId = id;
      render(result);
    } catch (error) {
      setToast(error.message, true);
      renderConfiguration(state.data);
    } finally {
      state.switchingModel = false;
    }
  }

  function startNewModel() {
    if (state.configDirty && !window.confirm('放弃尚未保存的编辑并新增模型？')) return;
    state.editingModelId = '';
    state.loadedConfig = true;
    state.configDirty = false;
    $('modelName').value = '新模型';
    $('endpoint').value = 'https://api.openai.com/v1';
    $('model').value = 'gpt-4o-mini';
    $('protocol').value = 'chat_completions';
    $('key').value = '';
    $('profile').value = clientPresets.basalt.profile;
    $('ua').value = 'BasaltClient/1.0 (+https://github.com/kurohanekaoruko/BasaltClient)';
    $('title').value = 'Basalt Client';
    $('referer').value = 'https://github.com/kurohanekaoruko/BasaltClient';
    $('extraHeaderName').value = '';
    $('extraHeaderValue').value = '';
    detectClientPreset();
    $('configDirty').textContent = '填写后保存为新模型';
    $('modelDialogTitle').textContent = '添加模型';
    $('removeModel').hidden = true;
    showFeedback('configFeedback', '');
    openModelDialog();
  }

  function openModelDialog() {
    const dialog = $('modelDialog');
    if (!dialog.open) dialog.showModal();
    window.setTimeout(() => $('modelName').focus({ preventScroll: true }), 0);
  }

  function closeModelDialog() {
    if ($('modelDialog').open) $('modelDialog').close();
    state.configDirty = false;
  }

  function editModel(id) {
    const model = (Array.isArray(state.data?.models) ? state.data.models : []).find((entry) => entry.id === id);
    if (!model) return;
    if (state.configDirty && !window.confirm('放弃尚未保存的模型修改？')) return;
    state.editingModelId = id;
    state.loadedConfig = true;
    state.configDirty = false;
    $('modelName').value = model.name || '新模型';
    $('endpoint').value = model.endpoint || '';
    $('model').value = model.model || '';
    $('protocol').value = model.protocol || 'chat_completions';
    $('key').value = '';
    $('profile').value = model.profile || '';
    $('ua').value = model.userAgent || '';
    $('title').value = model.xTitle || '';
    $('referer').value = model.httpReferer || '';
    $('extraHeaderName').value = model.extraHeaderName || '';
    $('extraHeaderValue').value = model.extraHeaderValue || '';
    $('modelDialogTitle').textContent = '编辑模型';
    $('removeModel').hidden = false;
    $('configDirty').textContent = '修改仅在保存后生效';
    detectClientPreset();
    showFeedback('configFeedback', '');
    openModelDialog();
  }

  function stateTone(task) {
    if (!task) return 'neutral';
    if (task.state === 'awaiting_confirmation') return 'warning';
    if (task.state === 'failed' || task.state === 'rejected') return 'error';
    if (task.state === 'completed_unverified') return 'neutral';
    if (task.state === 'cancelled') return 'neutral';
    return 'neutral';
  }

  function actionPresentation(action) {
    const [title, description] = actionLabels[action.type] || ['受限动作', '动作类型不在已知显示列表中。'];
    const details = [];
    const add = (name, value) => details.push([name, value]);
    if (['move', 'jump'].includes(action.type)) { add('前进', action.forward); add('横移', action.strafe); add('持续时间', `${action.ticks} tick`); }
    if (action.type === 'navigate') add('目标坐标', `${action.targetX}, ${action.targetY}, ${action.targetZ}`);
    if (action.type === 'look') { add('水平转动', `${action.yawDelta}°`); add('垂直转动', `${action.pitchDelta}°`); }
    if (['mine', 'place'].includes(action.type)) add('世界坐标', `${action.targetX}, ${action.targetY}, ${action.targetZ}`);
    if (['collect', 'attack'].includes(action.type)) add('目标实体 ID', action.entityId);
    if (action.type === 'place') add('物品', action.itemId);
    if (action.type === 'inventory_move') { add('源菜单槽位', action.sourceSlot); add('目标菜单槽位', action.targetSlot); }
    if (action.type === 'craft') add('配方 ID', action.recipeId);
    if (action.type === 'select_hotbar') add('快捷栏槽位', action.sourceSlot);
    if (action.type === 'wait') add('持续时间', `${action.ticks} tick`);
    return { title, description, details };
  }

  function renderAction(task) {
    const action = Array.isArray(task.actions) ? task.actions[0] : null;
    $('actionCard').hidden = !action;
    $('confirmationArea').hidden = !(task.state === 'awaiting_confirmation' && action);
    if (!action) return;
    const presentation = actionPresentation(action);
    setText('actionTitle', presentation.title);
    setText('actionDescription', presentation.description);
    setText('actionEyebrow', `NEXT ACTION · ${action.index || 1}`);
    $('actionJson').textContent = JSON.stringify(action, null, 2);
    const details = $('actionDetails');
    details.replaceChildren();
    for (const [name, value] of presentation.details) {
      const pair = document.createElement('div');
      const term = document.createElement('dt');
      const description = document.createElement('dd');
      term.textContent = name;
      description.textContent = String(value);
      pair.append(term, description);
      details.append(pair);
    }
  }

  function renderTask(task) {
    const hasTask = task && typeof task === 'object';
    $('taskEmpty').hidden = hasTask;
    $('taskContent').hidden = !hasTask;
    $('taskState').className = `state-tag ${stateTone(task)}`;
    $('taskState').textContent = hasTask ? (stateLabels[task.state] || task.state) : '待命';
    if (!hasTask) return;
    setText('taskId', `TASK / ${String(task.id || '').slice(0, 8).toUpperCase()}`);
    setText('taskGoal', task.goal || '未命名任务');
    setText('taskMessage', task.message || '');
    const remaining = Number(task.planLength) > 1
      ? `本地脚本 · 第 ${Number(task.actionIndex || 0) + 1} 步 / ${Number(task.planLength)}` : '';
    setText('taskModeLabel', task.executionMode === 'script' ? '本地固定任务 · 无 LLM' : task.autonomous ? (remaining || '自主执行') : '逐步确认');
    setText('taskSteps', `${Number(task.steps) || 0} / ${Number(task.maxSteps) || (task.autonomous ? 100 : 10)}`);
    setText('lastStep', task.lastStep ? `${task.lastStep} · ${task.lastStepState || '状态未知'}` : '尚未执行');
    renderAction(task);
    if (task.state === 'awaiting_confirmation') showContext(true);
    if (task.state !== 'awaiting_confirmation') showFeedback('confirmFeedback', '');
  }

  function scrollConversation() {
    const log = $('conversationLog');
    log.scrollTop = log.scrollHeight;
    state.unreadIds.clear();
    state.unread = 0;
    $('latestMessages').hidden = true;
  }

  const activityKinds = new Set(['thinking', 'tool_call', 'planning', 'script', 'research', 'action', 'result', 'status']);
  const activityStatuses = {
    running: ['运行中', '◌'], completed: ['已完成', '✓'], failed: ['失败', '!'],
    cancelled: ['已取消', '−'], blocked: ['被拦截', '⊘'], recorded: ['记录', '·']
  };
  const eventLabels = { planning: '规划状态', script: '脚本计划', research: '资料查询记录', action: '动作事件', result: '执行结果', status: '状态记录' };

  function textValue(value) {
    return value == null ? '' : typeof value === 'string' ? value : boundedJson(value);
  }

  // Bound raw payloads independently from reply text, including nested or oversized tool results.
  function boundedJson(value, maxLength = 12000) {
    const seen = new WeakSet();
    const visit = (item, depth) => {
      if (typeof item === 'string') return item.length > 4000 ? `${item.slice(0, 4000)}…（已截断）` : item;
      if (!item || typeof item !== 'object') return item;
      if (seen.has(item)) return '[重复引用]';
      if (depth >= 6) return '[嵌套内容已省略]';
      seen.add(item);
      if (Array.isArray(item)) {
        const values = item.slice(0, 40).map((entry) => visit(entry, depth + 1));
        if (item.length > 40) values.push(`… 另有 ${item.length - 40} 项`);
        return values;
      }
      const entries = Object.entries(item);
      const result = Object.create(null);
      for (const [key, entry] of entries.slice(0, 40)) result[key.slice(0, 120)] = visit(entry, depth + 1);
      if (entries.length > 40) result['…'] = `另有 ${entries.length - 40} 个字段`;
      return result;
    };
    let text;
    try { text = JSON.stringify(visit(value, 0), null, 2) ?? String(value); }
    catch { text = '[无法显示此内容]'; }
    return text.length > maxLength ? `${text.slice(0, maxLength)}\n…（显示内容已截断）` : text;
  }

  function safeLink(value) {
    if (!/^https?:\/\//i.test(value) || /[\u0000-\u0020\u007f]/.test(value)) return null;
    try {
      const url = new URL(value);
      return ['http:', 'https:'].includes(url.protocol) ? url.href : null;
    } catch { return null; }
  }

  function appendInline(parent, source, depth = 0) {
    const pattern = /`([^`\n]+)`|\*\*([^\n]+?)\*\*|\[([^\]\n]+)\]\(([^)\s]+)\)/g;
    let previous = 0;
    for (const match of source.matchAll(pattern)) {
      parent.append(document.createTextNode(source.slice(previous, match.index)));
      if (match[1] != null) {
        const code = document.createElement('code');
        code.textContent = match[1];
        parent.append(code);
      } else if (match[2] != null && depth < 3) {
        const strong = document.createElement('strong');
        appendInline(strong, match[2], depth + 1);
        parent.append(strong);
      } else if (match[3] != null && safeLink(match[4])) {
        const link = document.createElement('a');
        link.textContent = match[3];
        link.href = safeLink(match[4]);
        link.target = '_blank';
        link.rel = 'noopener noreferrer';
        parent.append(link);
      } else parent.append(document.createTextNode(match[0]));
      previous = match.index + match[0].length;
    }
    parent.append(document.createTextNode(source.slice(previous)));
  }

  // A deliberately small Markdown subset. Model content only enters text nodes, never HTML.
  function renderMarkdown(container, value) {
    const full = textValue(value);
    const source = full.length > 64000 ? `${full.slice(0, 64000)}\n\n…（显示内容已截断）` : full;
    if (container._markdown === source) return;
    container._markdown = source;
    const fragment = document.createDocumentFragment();
    const lines = source.replace(/\r\n?/g, '\n').split('\n');
    let index = 0;
    const fenceAt = (line) => /^ {0,3}(`{3,}|~{3,})([^\s`]*)[^\n]*$/.exec(line);
    const listAt = (line) => /^ {0,3}(?:([-+*])|(\d{1,6})[.)])\s+(.+)$/.exec(line);
    const blockAt = (line) => !line.trim() || fenceAt(line) || listAt(line) || /^ {0,3}(?:#{1,4}\s|>\s?)/.test(line);
    while (index < lines.length) {
      const line = lines[index];
      if (!line.trim()) { index++; continue; }
      const fence = fenceAt(line);
      if (fence) {
        const block = document.createElement('div');
        block.className = 'message-code';
        const label = document.createElement('div');
        label.className = 'message-code-label';
        label.textContent = fence[2].replace(/[^\w.+#-]/g, '').slice(0, 30) || '代码';
        const pre = document.createElement('pre');
        const code = document.createElement('code');
        const content = [];
        index++;
        while (index < lines.length) {
          const closing = /^ {0,3}(`{3,}|~{3,})\s*$/.exec(lines[index]);
          if (closing && closing[1][0] === fence[1][0] && closing[1].length >= fence[1].length) { index++; break; }
          content.push(lines[index++]);
        }
        code.textContent = content.join('\n');
        pre.tabIndex = 0;
        pre.setAttribute('aria-label', `${label.textContent} 代码`);
        pre.append(code);
        block.append(label, pre);
        fragment.append(block);
        continue;
      }
      const heading = /^ {0,3}(#{1,4})\s+(.+)$/.exec(line);
      if (heading) {
        const node = document.createElement(`h${heading[1].length + 2}`);
        appendInline(node, heading[2]);
        fragment.append(node);
        index++;
        continue;
      }
      const item = listAt(line);
      if (item) {
        const ordered = item[2] != null;
        const list = document.createElement(ordered ? 'ol' : 'ul');
        if (ordered) list.start = Number(item[2]);
        while (index < lines.length) {
          const entry = listAt(lines[index]);
          if (!entry || (entry[2] != null) !== ordered) break;
          const li = document.createElement('li');
          appendInline(li, entry[3]);
          list.append(li);
          index++;
        }
        fragment.append(list);
        continue;
      }
      const quote = /^ {0,3}>\s?(.*)$/.exec(line);
      const paragraph = document.createElement(quote ? 'blockquote' : 'p');
      appendInline(paragraph, quote ? quote[1] : line);
      index++;
      while (!quote && index < lines.length && !blockAt(lines[index])) {
        paragraph.append(document.createElement('br'));
        appendInline(paragraph, lines[index++]);
      }
      fragment.append(paragraph);
    }
    container.replaceChildren(fragment);
  }

  function normalizeMessages(messages) {
    const unique = new Map();
    if (!Array.isArray(messages)) return [];
    messages.forEach((message, index) => {
      if (!message || typeof message !== 'object') return;
      const id = String(message.id ?? `legacy:${message.taskId || ''}:${message.createdAt || ''}:${message.kind || ''}:${index}`);
      unique.set(id, { ...message, id });
    });
    return [...unique.values()].slice(-200);
  }

  function formatElapsed(details, now = Date.now()) {
    const started = Number(details.startedAt);
    const finished = Number(details.finishedAt);
    const supplied = Number(details.elapsedMs);
    const hasStart = details.startedAt != null && Number.isFinite(started) && started > 0;
    let elapsed = null;
    if (details.status === 'running' && hasStart) elapsed = now - started;
    else if (details.elapsedMs != null && Number.isFinite(supplied)) elapsed = supplied;
    else if (hasStart && details.finishedAt != null && Number.isFinite(finished)) elapsed = finished - started;
    if (elapsed == null) return '';
    const seconds = Math.max(0, elapsed) / 1000;
    if (seconds < 60) return `${seconds < 10 ? seconds.toFixed(1) : Math.floor(seconds)} 秒`;
    return `${Math.floor(seconds / 60)} 分 ${Math.floor(seconds % 60)} 秒`;
  }

  function parameterPreview(value) {
    if (value == null) return '';
    return (typeof value === 'string' ? value : boundedJson(value, 320)).replace(/\s+/g, ' ').slice(0, 180);
  }

  function createDisclosure(className, label) {
    const node = document.createElement('details');
    node.className = className;
    const summary = document.createElement('summary');
    summary.textContent = label;
    const content = document.createElement('div');
    content.className = 'message-disclosure-content';
    node.append(summary, content);
    return { node, summary, content };
  }

  function makeMessage(message) {
    const row = document.createElement('article');
    const heading = document.createElement('div');
    heading.className = 'message-heading';
    const role = document.createElement('strong');
    const time = document.createElement('time');
    heading.append(role, time);
    const body = document.createElement('div');
    body.className = 'message-text markdown-body';
    const reason = createDisclosure('message-reason', '思路摘要');
    const explanation = document.createElement('p');
    explanation.className = 'disclosure-hint';
    explanation.textContent = '模型公开提供的简短决策依据';
    const reasoning = document.createElement('div');
    reasoning.className = 'markdown-body';
    reason.content.append(explanation, reasoning);
    const plan = createDisclosure('message-plan', '计划动作');
    const planCode = document.createElement('pre');
    plan.content.append(planCode);
    const activity = createDisclosure('message-activity', '');
    const icon = document.createElement('span');
    icon.className = 'activity-icon';
    icon.setAttribute('aria-hidden', 'true');
    const title = document.createElement('span');
    title.className = 'activity-title';
    const preview = document.createElement('span');
    preview.className = 'activity-preview';
    const status = document.createElement('span');
    status.className = 'activity-status';
    const elapsed = document.createElement('span');
    elapsed.className = 'activity-elapsed';
    elapsed.setAttribute('aria-live', 'off');
    const chevron = document.createElement('span');
    chevron.className = 'activity-chevron';
    chevron.textContent = '›';
    chevron.setAttribute('aria-hidden', 'true');
    activity.summary.replaceChildren(icon, title, preview, status, elapsed, chevron);
    const note = document.createElement('div');
    note.className = 'activity-note markdown-body';
    activity.content.append(note);
    const payloads = {};
    for (const [key, label] of [['input', '参数'], ['output', '结果'], ['legacy', '事件详情']]) {
      const section = document.createElement('div');
      section.className = 'activity-payload';
      const caption = document.createElement('div');
      caption.className = 'activity-payload-label';
      caption.textContent = `${label} · 有界展示`;
      const code = document.createElement('pre');
      code.tabIndex = 0;
      code.setAttribute('aria-label', label);
      section.append(caption, code);
      activity.content.append(section);
      payloads[key] = { section, code };
    }
    row.append(heading, body, reason.node, plan.node, activity.node);
    row._parts = { heading, role, time, body, reason, reasoning, plan, planCode, activity, icon, title, preview, status, elapsed, note, payloads };
    patchMessage(row, message);
    return row;
  }

  function patchMessage(row, message) {
    const signature = JSON.stringify(message);
    if (row._signature === signature) return false;
    row._signature = signature;
    const parts = row._parts;
    const details = message.details && typeof message.details === 'object' ? message.details : {};
    const activity = message.role !== 'user' && activityKinds.has(message.kind);
    const role = ['user', 'assistant', 'system', 'tool'].includes(message.role) ? message.role : 'system';
    row.className = `conversation-message message-${role}${activity ? ' message-event' : ''}${message.kind === 'error' ? ' message-error' : ''}`;
    row.dataset.messageId = String(message.id);
    row.dataset.kind = String(message.kind || 'message');
    parts.heading.hidden = activity;
    parts.body.hidden = activity;
    parts.activity.node.hidden = !activity;
    parts.role.textContent = { user: '你', assistant: 'Basalt', tool: '工具', system: '系统' }[role];
    const date = new Date(message.createdAt);
    parts.time.textContent = formatTime(message.createdAt);
    if (Number.isFinite(date.getTime())) parts.time.dateTime = date.toISOString();
    else parts.time.removeAttribute('datetime');
    const reply = message.kind === 'decision' && details.summary ? details.summary : message.text;
    if (!activity) renderMarkdown(parts.body, reply || '');
    parts.reason.node.hidden = activity || message.kind !== 'decision' || !details.decision;
    if (!parts.reason.node.hidden) renderMarkdown(parts.reasoning, details.decision);
    const action = details.action || (details.type ? details : null);
    parts.plan.node.hidden = activity || !action;
    if (!parts.plan.node.hidden) {
      parts.plan.summary.textContent = `计划动作 · ${actionPresentation(action).title}（执行以工具记录为准）`;
      parts.planCode.textContent = boundedJson(action);
    }
    if (!activity) { row._activity = null; return true; }
    const structured = message.kind === 'tool_call' || message.kind === 'thinking';
    const status = structured && Object.hasOwn(activityStatuses, details.status) ? details.status : 'recorded';
    row.dataset.status = status;
    row._activity = { ...details, status };
    parts.icon.textContent = message.kind === 'thinking' ? '◇' : activityStatuses[status][1];
    parts.title.textContent = message.kind === 'thinking' ? `规划${details.toolName ? ` · ${details.toolName}` : ''}`
      : message.kind === 'tool_call' ? textValue(details.toolName || '工具调用') : eventLabels[message.kind];
    let note = textValue(message.text);
    if (message.kind === 'result') note = executionResults[note.split(' · ').pop()] || note;
    if (message.kind === 'thinking' && !note && status === 'running') note = '等待模型返回公开回复与决策依据';
    parts.preview.textContent = parameterPreview(message.kind === 'tool_call' ? (details.input ?? note) : note);
    parts.status.textContent = structured && status === 'recorded' ? '状态未提供' : activityStatuses[status][0];
    parts.elapsed.textContent = formatElapsed(row._activity);
    parts.elapsed.hidden = !parts.elapsed.textContent;
    parts.note.hidden = !note;
    if (note) renderMarkdown(parts.note, note);
    for (const key of ['input', 'output', 'legacy']) {
      const value = key === 'legacy' ? (!structured && Object.keys(details).length ? details : undefined) : details[key];
      const payload = parts.payloads[key];
      payload.section.hidden = value === undefined;
      if (value !== undefined) {
        const text = boundedJson(value);
        if (payload.code.textContent !== text) payload.code.textContent = text;
      }
    }
    return true;
  }

  function refreshActivityClocks() {
    for (const row of state.messages.values()) {
      if (row._activity?.status !== 'running') continue;
      const label = formatElapsed(row._activity);
      if (row._parts.elapsed.textContent !== label) row._parts.elapsed.textContent = label;
      row._parts.elapsed.hidden = !label;
    }
  }

  function renderConversation(messages = []) {
    const entries = normalizeMessages(messages);
    const log = $('conversationLog');
    const list = $('conversationList');
    const following = state.scrollToLatest || log.scrollHeight - log.scrollTop - log.clientHeight < 64;
    const top = log.getBoundingClientRect().top;
    const anchors = following ? [] : [...list.children].map((node) => ({ node, top: node.getBoundingClientRect().top, bottom: node.getBoundingClientRect().bottom }))
      .filter((anchor) => anchor.bottom > top);
    const previousCount = state.messages.size;
    let added = 0, statusChanges = 0;
    const ids = new Set(entries.map((message) => message.id));
    for (const [id, node] of state.messages) {
      if (ids.has(id)) continue;
      node.remove();
      state.messages.delete(id);
      state.unreadIds.delete(id);
    }
    entries.forEach((message, index) => {
      let node = state.messages.get(message.id);
      if (node) {
        const previousStatus = node._activity?.status;
        patchMessage(node, message);
        if (previousStatus && previousStatus !== node._activity?.status) statusChanges++;
      } else {
        node = makeMessage(message);
        state.messages.set(message.id, node);
        if (!following && previousCount > 0) state.unreadIds.add(message.id);
        added++;
      }
      // Preserve existing nodes, native details state and focus, including during reordering.
      if (list.children[index] !== node) list.insertBefore(node, list.children[index] || null);
    });
    $('conversationEmpty').hidden = entries.length > 0;
    if (following || previousCount === 0) scrollConversation();
    else {
      const anchor = anchors.find((entry) => entry.node.isConnected);
      if (anchor) log.scrollTop += anchor.node.getBoundingClientRect().top - anchor.top;
      state.unread = state.unreadIds.size;
      $('latestMessages').hidden = state.unread === 0;
      $('latestMessages').textContent = `${state.unread} 条新消息 ↓`;
    }
    if (previousCount && (added || statusChanges)) {
      $('conversationAnnouncement').textContent = [added ? `新增 ${added} 条消息` : '', statusChanges ? `${statusChanges} 项活动状态已更新` : ''].filter(Boolean).join('，');
    }
    state.scrollToLatest = false;
  }

  function renderControls(data, task) {
    if (!$('view-scripts').hidden) loadScriptCatalog();
    const paused = data.paused === true;
    $('pauseTask').textContent = paused ? '继续 AI' : '暂停 AI';
    $('pauseTask').disabled = !state.online || state.pending.has('pause');
    $('pauseTask').setAttribute('aria-pressed', String(paused));
    $('confirmTask').disabled = paused || state.pending.has('confirm') || task?.confirmationPending === true;
    $('pauseScript').textContent = paused ? '继续' : '暂停';
    $('pauseScript').disabled = !state.online || state.pending.has('pause');
    $('startScript').disabled = !state.online || state.pending.has('script') || !['ready', 'compat'].includes(scriptCatalogState) || !selectedScript();
    $('reloadScriptCatalog').disabled = !state.online || scriptCatalogState === 'loading';
    setText('scriptModeState', data.executionMode === 'script' ? '脚本模式 · 无模型请求' : 'LLM 模式');
    setText('switchScriptMode', data.executionMode === 'script' ? '切换 LLM 模式' : '仅使用脚本模式');
    const script = task?.script;
    if (!script) {
      setText('scriptProgress', '尚无固定任务；启动前请确认上方执行账号。');
      return;
    }
    const progress = [script.phaseLabel || stateLabels[task.state] || task.state, script.quantity + ' / ' + script.limit];
    if (script.kind === 'farm_crops' && script.harvested !== undefined && script.replanted !== undefined) {
      progress.push('已收获 ' + script.harvested + ' 株', '已补种 ' + script.replanted + ' 株');
    }
    if (script.returns !== undefined) progress.push('已返程 ' + script.returns + ' 次');
    if (script.deposited !== undefined) progress.push('已存 ' + script.deposited + ' 件');
    if (script.skipped !== undefined) progress.push('跳过 ' + script.skipped + ' 点');
    if (script.visibleOres !== undefined) progress.push('可见矿石 ' + script.visibleOres + ' 处');
    if (script.visibleDrops !== undefined) progress.push('掉落物 ' + script.visibleDrops + ' 组');
    if (task.message) progress.push(task.message);
    setText('scriptProgress', progress.join(' · '));
  }

  function makeQueueItem(task, index) {
    const row = document.createElement('div');
    row.className = 'queue-item';
    const position = document.createElement('span');
    position.className = 'queue-position';
    position.textContent = String(index + 1).padStart(2, '0');
    const content = document.createElement('div');
    const goal = document.createElement('p');
    const meta = document.createElement('small');
    goal.textContent = task.goal || '未命名任务';
    meta.textContent = `${stateLabels[task.state] || task.state}${task.createdAt ? ` · ${formatTime(task.createdAt)}` : ''}`;
    content.append(goal, meta);
    row.append(position, content);
    return row;
  }

  function renderQueue(queue = []) {
    const list = $('queueList');
    const count = Array.isArray(queue) ? queue.length : 0;
    setText('queueCount', count);
    list.replaceChildren();
    if (!count) {
      const empty = document.createElement('p');
      empty.className = 'compact-empty';
      empty.textContent = '没有排队中的任务。';
      list.append(empty);
      return;
    }
    queue.forEach((task, index) => list.append(makeQueueItem(task, index)));
  }

  function renderHistory(history = [], task, queue = []) {
    const list = $('historyList');
    const expanded = new Set([...list.querySelectorAll('details[open]')].map((entry) => entry.dataset.taskId));
    const entries = Array.isArray(history) ? [...history].reverse() : [];
    if (task && !entries.some((item) => item.id === task.id)) entries.unshift(task);
    const total = entries.length + queue.length;
    setText('totalTasks', total);
    setText('activeTasks', task && !terminalStates.has(task.state) ? 1 : 0);
    setText('waitingTasks', queue.length);
    setText('historyCount', entries.length);
    list.replaceChildren();
    if (!entries.length) {
      const empty = document.createElement('div');
      empty.className = 'empty-state';
      const orbit = document.createElement('div');
      orbit.className = 'empty-orbit small-orbit';
      orbit.setAttribute('aria-hidden', 'true');
      orbit.textContent = '↶';
      const heading = document.createElement('h3');
      heading.textContent = '还没有运行记录';
      const copy = document.createElement('p');
      copy.textContent = '提交的任务会出现在这里，记录仅保留在本次会话中。';
      const link = document.createElement('a');
      link.className = 'text-link';
      link.href = '#workspace';
      link.textContent = '创建第一个任务 →';
      empty.append(orbit, heading, copy, link);
      list.append(empty);
      return;
    }
    for (const item of entries) {
      const details = document.createElement('details');
      details.className = 'history-entry';
      details.dataset.taskId = item.id;
      details.open = expanded.has(item.id);
      const summary = document.createElement('summary');
      const goal = document.createElement('span');
      goal.className = 'history-goal';
      goal.textContent = item.goal || '未命名任务';
      const badge = document.createElement('span');
      badge.className = `state-tag ${stateTone(item)}`;
      badge.textContent = stateLabels[item.state] || item.state;
      const meta = document.createElement('span');
      meta.className = 'history-meta';
      meta.textContent = `${Number(item.steps) || 0} 步${item.createdAt ? ` · ${formatTime(item.createdAt)}` : ''}`;
      summary.append(goal, badge, meta);
      const body = document.createElement('div');
      body.className = 'history-detail';
      const message = document.createElement('p');
      message.textContent = item.message || '无详细信息';
      const step = document.createElement('span');
      step.className = 'mono';
      step.textContent = item.lastStep ? `${item.lastStep} · ${item.lastStepState || ''}` : '未执行动作';
      body.append(message, step);
      details.append(summary, body);
      list.append(details);
    }
  }

  function render(data) {
    if (!data || typeof data.connection !== 'string' || typeof data.configured !== 'boolean') {
      throw new Error('游戏服务返回了无效的状态。');
    }
    state.data = data;
    state.online = true;
    syncMiningDraft(data);
    state.authExpired = false;
    $('connectionBanner').hidden = true;
    renderControlTarget(data);
    renderServiceStatus(data);
    renderSnapshot(data.snapshot);
    renderApiAccess(data);
    renderConfiguration(data);
    const task = data.task && data.task !== 'null' ? data.task : null;
    const queue = Array.isArray(data.queue) ? data.queue : [];
    const history = Array.isArray(data.history) ? data.history : [];
    renderChanged('task', task, () => renderTask(task));
    renderChanged('queue', queue, () => renderQueue(queue));
    renderChanged('history', { history, task, queue }, () => renderHistory(history, task, queue));
    renderChanged('conversation', data.conversation || [], () => renderConversation(data.conversation));
    renderControls(data, task);
    setText('lastUpdated', `刚刚同步 · ${new Intl.DateTimeFormat('zh-CN', { hour: '2-digit', minute: '2-digit', second: '2-digit' }).format(new Date())}`);
  }

  function renderChanged(key, value, renderSection) {
    const signature = JSON.stringify(value);
    if (state.rendered.get(key) === signature) return;
    state.rendered.set(key, signature);
    renderSection();
  }

  async function refresh() {
    if (state.polling) return;
    state.polling = true;
    const revision = state.revision;
    try {
      const data = await api(statusPath);
      if (revision === state.revision) render(data);
    } catch (error) {
      syncFailure(error);
    } finally {
      state.polling = false;
      if (state.refreshQueued) {
        state.refreshQueued = false;
        refresh();
      }
    }
  }

  async function saveConfig(event) {
    event?.preventDefault();
    const form = $('configForm');
    if (!form.reportValidity()) return;
    const button = $('saveConfig');
    if (state.pending.has('config')) return;
    state.pending.add('config');
    state.revision++;
    button.disabled = true;
    button.textContent = '正在应用…';
    showFeedback('configFeedback', '');
    const body = {
      id: state.editingModelId,
      name: $('modelName').value.trim(),
      endpoint: $('endpoint').value.trim(), model: $('model').value.trim(), key: $('key').value,
      protocol: $('protocol').value,
      clearKey: false, profile: $('profile').value.trim(), userAgent: $('ua').value.trim(),
      title: $('title').value.trim(), referer: $('referer').value.trim(),
      extraHeaderName: $('extraHeaderName').value, extraHeaderValue: $('extraHeaderValue').value.trim()
    };
    try {
      const result = await api('/api/models', { method: 'POST', body: JSON.stringify(body) });
      if (result.ok === false) throw new Error(result.error || '配置无效');
      $('key').value = '';
      state.editingModelId = result.activeModelId || state.editingModelId;
      state.loadedConfig = true;
      state.configDirty = false;
      $('configDirty').textContent = '模型与密钥已保存到本机';
      showFeedback('configFeedback', result.configured ? '模型已保存并设为当前模型。' : '模型配置已保存；发送消息前请填写 API 密钥。', true);
      setToast('模型已保存。');
      render(result);
      closeModelDialog();
    } catch (error) {
      showFeedback('configFeedback', error.message);
      setToast(error.message, true);
    } finally {
      state.pending.delete('config');
      state.revision++;
      button.disabled = false;
      button.innerHTML = '应用配置 <span aria-hidden="true">→</span>';
    }
  }

  async function saveApiAccess(event) {
    event?.preventDefault();
    if (state.pending.has('api-scope') || !state.online) return;
    const selected = document.querySelector('input[name="apiScope"]:checked')?.value;
    if (!['limited', 'all'].includes(selected)) return;
    const fields = selected === 'limited'
      ? [...document.querySelectorAll('input[name="apiScopeField"]:checked')].map((input) => input.value)
      : [];
    if (selected === 'limited' && !fields.length) {
      showFeedback('apiAccessFeedback', '受限模式至少要允许读取一个状态类别。');
      return;
    }
    const button = $('saveApiAccess');
    state.pending.add('api-scope');
    state.revision++;
    updateApiScopeControls(normalizeApiAccess(state.data));
    button.textContent = '正在保存…';
    showFeedback('apiAccessFeedback', '正在更新外部 Agent API 读取权限…');
    try {
      const result = await api('/api/control/scope', {
        method: 'POST', body: JSON.stringify({ scope: selected, fields })
      });
      const returnedAccess = result?.apiAccess || result?.status?.apiAccess;
      if (returnedAccess && state.data) {
        state.data = { ...state.data, apiAccess: returnedAccess };
      }
      state.apiScopeDirty = false;
      const returned = normalizeApiAccess(state.data);
      state.apiScopeDraft = returnedAccess
        ? { scope: returned.scope, fields: [...returned.fieldKeys] }
        : { scope: selected, fields: [...fields] };
      showFeedback('apiAccessFeedback', '读取权限已保存。', true);
      setToast('外部 Agent API 读取权限已更新。');
      state.revision++;
      if (state.polling) state.refreshQueued = true;
      else await refresh();
    } catch (error) {
      showFeedback('apiAccessFeedback', error.message);
      setToast(error.message, true);
    } finally {
      state.pending.delete('api-scope');
      button.innerHTML = '保存读取权限 <span aria-hidden="true">→</span>';
      updateApiScopeControls(normalizeApiAccess(state.data));
    }
  }

  async function revealGameApiToken() {
    const button = $('revealGameToken');
    if (!state.online || state.pending.has('game-token')) return;
    const request = ++state.gameTokenRequest;
    state.pending.add('game-token');
    button.disabled = true;
    try {
      const result = await api('/api/game/token', { method: 'POST', body: '{}' });
      if (typeof result.token !== 'string' || !result.token) throw new Error('服务未返回 Game API 令牌。');
      if (request !== state.gameTokenRequest || !state.online || location.hash.slice(1) !== 'settings') return;
      const token = $('gameApiToken');
      token.textContent = result.token;
      token.hidden = false;
      $('hideGameToken').hidden = false;
      $('apiAccessToken').hidden = true;
      setToast('Game API 令牌已显示。请仅交付给你明确启动的 Agent。');
    } catch (error) {
      if (request === state.gameTokenRequest) setToast(error.message, true);
    } finally {
      state.pending.delete('game-token');
      button.disabled = false;
    }
  }

  function hideGameApiToken() {
    state.gameTokenRequest++;
    $('gameApiToken').textContent = '';
    $('gameApiToken').hidden = true;
    $('hideGameToken').hidden = true;
    $('apiAccessToken').hidden = false;
  }

  async function testModelConnection() {
    if (state.pending.has('model-test')) return;
    const form = $('configForm');
    if (!form.reportValidity()) return;
    const button = $('testModel');
    state.pending.add('model-test');
    button.disabled = true;
    button.textContent = '测试中…';
    showFeedback('configFeedback', '正在测试模型连接…');
    const body = {
      id: state.editingModelId,
      endpoint: $('endpoint').value.trim(),
      model: $('model').value.trim(),
      protocol: $('protocol').value,
      key: $('key').value,
      profile: $('profile').value.trim(),
      userAgent: $('ua').value.trim(),
      title: $('title').value.trim(),
      referer: $('referer').value.trim(),
      extraHeaderName: $('extraHeaderName').value,
      extraHeaderValue: $('extraHeaderValue').value.trim()
    };
    try {
      await api('/api/models/test', { method: 'POST', body: JSON.stringify(body) });
      showFeedback('configFeedback', '连接成功。未创建任务，也未发送游戏观察数据。', true);
    } catch (error) {
      showFeedback('configFeedback', error.message);
    } finally {
      state.pending.delete('model-test');
      button.disabled = false;
      button.textContent = '测试连接';
    }
  }

  async function removeModel() {
    if (!state.editingModelId || !window.confirm('删除此模型配置？此操作不可撤销。')) return;
    const button = $('removeModel');
    button.disabled = true;
    try {
      const result = await api('/api/models/remove', {
        method: 'POST', body: JSON.stringify({ id: state.editingModelId })
      });
      if (result.ok === false) throw new Error(result.error || '删除模型失败');
      state.editingModelId = result.activeModelId || '';
      state.loadedConfig = false;
      state.configDirty = false;
      render(result);
      closeModelDialog();
      setToast('模型已删除。');
    } catch (error) {
      setToast(error.message, true);
    } finally {
      button.disabled = false;
    }
  }

  async function submitTask(event, queued = false) {
    event?.preventDefault();
    if (state.pending.has('submit') || !state.online) return;
    if (!state.data?.configured) {
      showFeedback('taskFeedback', '请先在模型连接中应用配置。');
      return;
    }
    const goal = $('goal').value.trim();
    if (!goal) { $('goal').focus(); return; }
    if (state.consentEndpoint !== state.data.endpoint) {
      state.requestedConsentEndpoint = state.data.endpoint;
      state.consentQueued = queued;
      $('consentEndpoint').textContent = state.data.endpoint;
      $('dataConsentDialog').returnValue = '';
      if (!$('dataConsentDialog').open) $('dataConsentDialog').showModal();
      return;
    }
    const button = $('submitTask');
    state.pending.add('submit');
    state.revision++;
    button.disabled = true;
    $('queueMessage').disabled = true;
    showFeedback('taskFeedback', '');
    try {
      const intent = queued ? 'task' : 'auto';
      const result = await api('/api/messages', { method: 'POST', body: JSON.stringify({ message: goal, intent, consent: true, autonomous: state.autonomous }) });
      if (result.ok === false) throw new Error(result.error || '提交任务失败');
      if ($('goal').value.trim() === goal) {
        $('goal').value = '';
        resizeComposer();
      }
      showFeedback('taskFeedback', '');
      state.scrollToLatest = true;
      state.revision++;
      await refresh();
    } catch (error) {
      showFeedback('taskFeedback', error.message);
      setToast(error.message, true);
    } finally {
      state.pending.delete('submit');
      if (state.data && state.online) renderConfiguration(state.data);
    }
  }

  async function togglePause() {
    if (!state.online || state.pending.has('pause')) return;
    state.pending.add('pause');
    state.revision++;
    $('pauseTask').disabled = true;
    try {
      await api('/api/pause', { method: 'POST', body: JSON.stringify({ paused: !state.data?.paused }) });
      state.revision++;
      await refresh();
    } catch (error) {
      setToast(error.message, true);
    } finally {
      state.pending.delete('pause');
      if (state.data) renderControls(state.data, state.data.task);
    }
  }

  async function confirmTask() {
    const task = state.data?.task;
    if (state.pending.has('confirm') || !state.online || !task?.id || task.state !== 'awaiting_confirmation') return;
    state.pending.add('confirm');
    const button = $('confirmTask');
    button.disabled = true;
    showFeedback('confirmFeedback', '正在发送确认…', true);
    try {
      const result = await api(`/api/tasks/${encodeURIComponent(task.id)}/confirm`, { method: 'POST', body: '{}' });
      if (result.ok === false) throw new Error(result.error || '确认失败');
      showFeedback('confirmFeedback', '动作已确认，关闭游戏菜单后即可执行。', true);
      setToast(foregroundTarget(state.data) ? '已确认这一步，将由所选当前账号执行。' : '已确认这一步，将由所选独立会话执行。');
      await refresh();
    } catch (error) {
      showFeedback('confirmFeedback', error.message);
      setToast(error.message, true);
    } finally {
      state.pending.delete('confirm');
      button.disabled = !state.online || state.data?.paused || state.data?.task?.confirmationPending === true;
    }
  }

  async function emergencyStop() {
    const button = $('stopTask');
    button.disabled = true;
    try {
      const result = await api('/api/stop', { method: 'POST', body: '{}' });
      if (result.ok === false) throw new Error(result.error || '急停请求失败');
      setToast('急停请求已发送，等待游戏线程释放按键并清空队列。');
      await refresh();
    } catch (error) {
      setToast(error.message, true);
    } finally {
      button.disabled = false;
    }
  }

  function navigate() {
    const requested = location.hash.slice(1);
    const view = ['workspace', 'scripts', 'connection', 'settings', 'activity', 'capabilities'].includes(requested) ? requested : 'workspace';
    if (view !== 'settings') hideGameApiToken();
    document.querySelectorAll('.view').forEach((node) => { node.hidden = node.id !== `view-${view}`; });
    document.querySelectorAll('.nav-link').forEach((node) => {
      const active = node.dataset.view === view;
      node.classList.toggle('active', active);
      if (active) node.setAttribute('aria-current', 'page');
      else node.removeAttribute('aria-current');
    });
    const labels = { workspace: '对话', scripts: '脚本任务', connection: '模型连接', settings: '控制 API 设置', activity: '运行记录', capabilities: '能力与边界' };
    document.body.dataset.view = view;
    setText('breadcrumb', labels[view]);
    document.title = `${labels[view]} · Basalt AI`;
    if (view === 'scripts') loadScriptCatalog();
    if (view === 'connection') $('newModel').focus({ preventScroll: true });
    window.scrollTo({ top: 0, behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth' });
  }

  $('configForm').addEventListener('submit', saveConfig);
  $('executionMode').addEventListener('click', () => {
    state.autonomous = !state.autonomous;
    $('executionMode').setAttribute('aria-pressed', String(state.autonomous));
    $('executionMode').textContent = state.autonomous ? '自主' : '确认';
    $('executionMode').setAttribute('aria-label', state.autonomous
      ? '新任务模式：自主执行；点击切换为逐步确认'
      : '新任务模式：逐步确认；点击切换为自主执行');
  });
  $('apiAccessForm').addEventListener('submit', saveApiAccess);
  $('apiAccessForm').addEventListener('change', () => {
    if (state.pending.has('api-scope')) return;
    const scope = document.querySelector('input[name="apiScope"]:checked')?.value;
    if (!['limited', 'all'].includes(scope)) return;
    state.apiScopeDraft = {
      scope,
      fields: [...document.querySelectorAll('input[name="apiScopeField"]:checked')].map((input) => input.value)
    };
    state.apiScopeDirty = true;
    updateApiScopeControls(normalizeApiAccess(state.data));
    showFeedback('apiAccessFeedback', '');
  });
  $('revealGameToken').addEventListener('click', revealGameApiToken);
  $('hideGameToken').addEventListener('click', hideGameApiToken);
  $('testModel').addEventListener('click', testModelConnection);
  $('newModel').addEventListener('click', startNewModel);
  $('removeModel').addEventListener('click', removeModel);
  $('modelList').addEventListener('click', (event) => {
    const edit = event.target.closest('[data-model-edit]');
    if (edit) editModel(edit.dataset.modelEdit);
    if (event.target.closest('.empty-add-model')) startNewModel();
  });
  $('closeModelDialog').addEventListener('click', closeModelDialog);
  $('cancelModelDialog').addEventListener('click', closeModelDialog);
  $('modelDialog').addEventListener('cancel', (event) => {
    if (state.configDirty && !window.confirm('放弃尚未保存的模型修改？')) event.preventDefault();
    else state.configDirty = false;
  });
  $('composerModelSelect').addEventListener('change', (event) => selectModel(event.target.value));
  $('taskForm').addEventListener('submit', submitTask);
  const miningOres = new Set();
  const miningDrafts = new Map();
  const miningFields = ['miningBaseX', 'miningBaseY', 'miningBaseZ', 'miningDimension', 'miningMinY', 'miningMaxY', 'miningStorageRadius'];
  const scriptParameterInputs = new Map();
  const legacyScriptCatalog = [
    { kind: 'mine_selected', name: '自动搜矿与存储（兼容）', requiresMiningSettings: true,
      help: '多选矿物并设置基地。在范围内探索安全天然地形，满包返回基地附近存放，再继续工作。',
      safety: '搜矿会改动地形并操作基地箱子；保留工具与食物，不丢弃物品。危险、缺工具或返程受阻会停止，重启不自动恢复。',
      parameters: [
        { key: 'radius', label: '基地活动半径 · 格', hint: '以明确设置的基地为中心，只读取已加载区块。', minimum: 8, maximum: 256, defaultValue: 64 },
        { key: 'limit', label: '矿石上限 · 块', hint: '按确认采集的矿石计数；达到上限后返航存放。', minimum: 1, maximum: 4096, defaultValue: 256 },
        { key: 'seconds', label: '工作时间上限 · 秒', hint: '工作时间之外另有有界返航宽限。', minimum: 30, maximum: 86400, defaultValue: 3600 }
      ] },
    { kind: 'collect_items', name: '拾取附近掉落物（兼容）', requiresMiningSettings: false,
      help: '只拾取附近可见且有安全路线的掉落物，按真实背包新增数量确认进度。',
      safety: '达到目标、没有安全可达物品、出现危险或预算用尽即结束。不调用模型，不自动恢复旧任务。',
      parameters: [
        { key: 'radius', label: '拾取半径 · 格', hint: '以所选角色启动任务的位置为中心。', minimum: 4, maximum: 12, defaultValue: 8 },
        { key: 'limit', label: '拾取目标 · 件', hint: '按实际背包新增件数计算，不把实体消失直接视为拾取成功。', minimum: 1, maximum: 4096, defaultValue: 16 },
        { key: 'seconds', label: '时间上限 · 秒', hint: '包含行走与拾取，到时原地停止。', minimum: 30, maximum: 1800, defaultValue: 300 }
      ] }
  ];
  let scriptCatalog = [];
  let scriptCatalogState = 'idle';
  let selectedScriptKind = '';
  let scriptParameterDrafts = new Map();
  let miningSession = '';
  let miningCatalog = null;
  let miningCatalogAttempted = false;

  function selectedScript() {
    return scriptCatalog.find((script) => script.kind === selectedScriptKind);
  }

  function rememberScriptParameters() {
    if (selectedScriptKind && scriptParameterInputs.size) {
      scriptParameterDrafts.set(selectedScriptKind, new Map([...scriptParameterInputs].map(([key, input]) => [key, input.value])));
    }
  }

  function normalizeScriptCatalog(result) {
    if (result?.ok !== true || !Array.isArray(result.scripts) || !result.scripts.length || result.scripts.length > 64) {
      throw new Error('服务返回了无效的脚本目录。');
    }
    const kinds = new Set();
    return result.scripts.map((script) => {
      if (!script || typeof script.kind !== 'string' || !/^[a-z][a-z0-9_]{0,63}$/.test(script.kind) || kinds.has(script.kind)
          || !['name', 'help', 'safety'].every((key) => typeof script[key] === 'string' && script[key].trim())
          || typeof script.requiresMiningSettings !== 'boolean' || !Array.isArray(script.parameters) || !script.parameters.length || script.parameters.length > 16) {
        throw new Error('脚本目录的任务定义无效；请重新读取或更新客户端。');
      }
      kinds.add(script.kind);
      const keys = new Set();
      const parameters = script.parameters.map((parameter) => {
        if (!parameter || typeof parameter.key !== 'string' || !/^[a-z][a-zA-Z0-9_]{0,39}$/.test(parameter.key)
            || ['kind', 'mining', 'constructor', 'prototype'].includes(parameter.key) || keys.has(parameter.key)
            || typeof parameter.label !== 'string' || !parameter.label.trim() || typeof parameter.hint !== 'string'
            || ![parameter.minimum, parameter.maximum, parameter.defaultValue].every(Number.isSafeInteger)
            || parameter.minimum > parameter.maximum || parameter.defaultValue < parameter.minimum || parameter.defaultValue > parameter.maximum) {
          throw new Error('脚本目录的参数范围或默认值无效。');
        }
        keys.add(parameter.key);
        return { key: parameter.key, label: parameter.label, hint: parameter.hint,
          minimum: parameter.minimum, maximum: parameter.maximum, defaultValue: parameter.defaultValue };
      });
      if (!['radius', 'limit', 'seconds'].every((key) => keys.has(key))) throw new Error('脚本目录缺少活动半径、数量或时间参数。');
      return { kind: script.kind, name: script.name, help: script.help, safety: script.safety,
        requiresMiningSettings: script.requiresMiningSettings, parameters };
    });
  }

  function renderScriptParameters() {
    const script = selectedScript();
    const container = $('scriptParameters');
    container.replaceChildren(); scriptParameterInputs.clear();
    const mining = script?.requiresMiningSettings === true;
    $('miningOptions').hidden = !mining; $('miningOptions').disabled = !mining;
    setText('scriptHelp', script?.help || '请选择目录中的固定任务。');
    setText('scriptSafety', script?.safety || '读取有效目录后才能启动脚本。');
    if (!script) return;
    const saved = scriptParameterDrafts.get(script.kind);
    for (const parameter of script.parameters) {
      const field = document.createElement('div');
      const label = document.createElement('label'); label.className = 'field-label';
      const input = document.createElement('input');
      input.id = `scriptParameter-${parameter.key}`; input.name = parameter.key;
      input.type = 'number'; input.step = '1'; input.required = true;
      input.min = String(parameter.minimum); input.max = String(parameter.maximum);
      input.defaultValue = String(parameter.defaultValue); input.value = saved?.get(parameter.key) ?? input.defaultValue;
      label.htmlFor = input.id; label.textContent = parameter.label;
      const hint = document.createElement('p'); hint.id = `${input.id}-hint`; hint.className = 'field-help';
      hint.textContent = `${parameter.hint} 范围 ${parameter.minimum}–${parameter.maximum}；默认 ${parameter.defaultValue}。`;
      input.setAttribute('aria-describedby', hint.id);
      field.append(label, input, hint); container.append(field); scriptParameterInputs.set(parameter.key, input);
    }
    if (mining) loadMiningCatalog();
  }

  function renderScriptDirectory(preserveValues = true) {
    if (preserveValues) rememberScriptParameters();
    const select = $('scriptKind'); select.replaceChildren();
    for (const script of scriptCatalog) {
      const option = document.createElement('option'); option.value = script.kind; option.textContent = script.name; select.append(option);
    }
    if (!scriptCatalog.some((script) => script.kind === selectedScriptKind)) selectedScriptKind = scriptCatalog[0]?.kind || '';
    if (!scriptCatalog.length) {
      const option = document.createElement('option'); option.value = ''; option.textContent = '等待读取脚本目录…'; select.append(option);
    }
    select.value = selectedScriptKind;
    select.disabled = !['ready', 'compat'].includes(scriptCatalogState);
    renderScriptParameters();
  }

  async function loadScriptCatalog(force = false) {
    // One automatic request per page, not one request per status poll. Further attempts are explicit.
    if (!state.online || state.authExpired || scriptCatalogState === 'loading' || !force && scriptCatalogState !== 'idle') return;
    scriptCatalogState = 'loading';
    $('scriptKind').disabled = true; $('startScript').disabled = true; $('reloadScriptCatalog').disabled = true;
    $('scriptKind').setAttribute('aria-busy', 'true');
    setText('scriptCatalogStatus', '正在读取当前服务的内置脚本目录…');
    const controller = new AbortController();
    const timeout = window.setTimeout(() => controller.abort(), 8000);
    try {
      scriptCatalog = normalizeScriptCatalog(await api('/api/scripts/catalog', { signal: controller.signal }));
      scriptCatalogState = 'ready'; renderScriptDirectory();
      setText('scriptCatalogStatus', `已从当前服务读取 ${scriptCatalog.length} 项任务；参数与安全边界由目录提供。`);
    } catch (error) {
      if ([404, 405, 501].includes(error.status)) {
        scriptCatalog = legacyScriptCatalog;
        scriptCatalogState = 'compat'; renderScriptDirectory();
        setText('scriptCatalogStatus', '兼容模式：旧服务不支持脚本目录，仅显示原有两项任务。升级客户端后可重新读取完整目录。');
      } else {
        scriptCatalogState = 'error';
        setText('scriptCatalogStatus', `无法读取脚本目录：${controller.signal.aborted ? '请求超时。' : error.message} 不会自动重复请求，请点击“重新读取目录”重试。`);
        if (error.authExpired) syncFailure(error);
      }
    } finally {
      window.clearTimeout(timeout);
      $('scriptKind').setAttribute('aria-busy', 'false');
      if (state.data) renderControls(state.data, state.data.task);
    }
  }

  function syncMiningDraft(data) {
    const session = `${data.controlTarget || 'local_player'}:${data.sessionId || data.actorName || 'default'}`;
    if (session === miningSession) return;
    rememberScriptParameters();
    if (miningSession) miningDrafts.set(miningSession, { kind: selectedScriptKind, parameters: new Map(scriptParameterDrafts),
      values: miningFields.map((id) => $(id).value), ores: [...miningOres] });
    miningSession = session;
    const draft = miningDrafts.get(session);
    selectedScriptKind = draft?.kind || ''; scriptParameterDrafts = new Map(draft?.parameters || []);
    const values = draft?.values || ['', '', '', 'minecraft:overworld', '-64', '319', '8'];
    miningFields.forEach((id, index) => { $(id).value = values[index]; });
    miningOres.clear(); (draft?.ores || []).forEach((id) => miningOres.add(id));
    $('oreSearch').value = ''; renderMiningOres(); renderScriptDirectory(false);
    showFeedback('scriptFeedback', '');
    if (miningDrafts.size > 16) miningDrafts.delete(miningDrafts.keys().next().value);
  }
  async function loadMiningCatalog() {
    if (miningCatalog || miningCatalogAttempted || state.pending.has('ore-catalog') || !state.online || !selectedScript()?.requiresMiningSettings) return;
    miningCatalogAttempted = true;
    state.pending.add('ore-catalog');
    try {
      const result = await api('/api/mining-ores');
      miningCatalog = Array.isArray(result.ores) ? result.ores : [];
      renderMiningOres();
    } catch (error) {
      showFeedback('scriptFeedback', `无法读取矿物列表：${error.message} 可点击“重新读取目录”重试。`);
      if (error.authExpired) syncFailure(error);
    }
    finally { state.pending.delete('ore-catalog'); }
  }
  function renderMiningOres() {
    const query = $('oreSearch').value.trim().toLowerCase();
    const select = $('oreSelection'); select.replaceChildren();
    for (const ore of miningCatalog || []) {
      if (!`${ore.id} ${ore.name}`.toLowerCase().includes(query) && !miningOres.has(ore.id)) continue;
      const option = document.createElement('option'); option.value = ore.id;
      option.textContent = `${ore.name} · ${ore.id}`; option.selected = miningOres.has(ore.id); select.append(option);
    }
    setText('oreSelectionCount', `已选 ${miningOres.size} 种（最多 64）`);
  }
  function scriptKindChanged() {
    rememberScriptParameters(); selectedScriptKind = $('scriptKind').value;
    renderScriptParameters(); showFeedback('scriptFeedback', '');
    if (state.data) renderControls(state.data, state.data.task);
  }
  $('oreSearch').addEventListener('focus', loadMiningCatalog);
  $('oreSearch').addEventListener('input', renderMiningOres);
  $('oreSelection').addEventListener('change', () => {
    for (const option of $('oreSelection').options) {
      if (option.selected && miningOres.size < 64) miningOres.add(option.value);
      else if (!option.selected) miningOres.delete(option.value);
    }
    renderMiningOres();
  });
  $('miningBaseHere').addEventListener('click', () => {
    const snapshot = state.data?.snapshot;
    if (!snapshot?.available || ![snapshot.x, snapshot.y, snapshot.z].every(Number.isFinite)
        || typeof snapshot.dimension !== 'string' || !snapshot.dimension) { showFeedback('scriptFeedback', '请先连接所选账号，并允许读取它的位置。'); return; }
    $('miningBaseX').value = Math.floor(snapshot.x); $('miningBaseY').value = Math.floor(snapshot.y); $('miningBaseZ').value = Math.floor(snapshot.z);
    $('miningDimension').value = snapshot.dimension;
  });
  $('reloadScriptCatalog').addEventListener('click', () => {
    if (!miningCatalog) miningCatalogAttempted = false;
    loadScriptCatalog(true);
  });
  $('scriptForm').addEventListener('submit', async (event) => {
    event.preventDefault();
    if (!$('scriptForm').reportValidity() || state.pending.has('script') || !state.online || !['ready', 'compat'].includes(scriptCatalogState)) return;
    const script = selectedScript();
    if (!script) { showFeedback('scriptFeedback', '请先从有效目录中选择任务。'); return; }
    const session = miningSession;
    state.pending.add('script'); $('startScript').disabled = true;
    try {
      const request = { kind: script.kind };
      for (const parameter of script.parameters) {
        const input = scriptParameterInputs.get(parameter.key);
        const value = Number(input?.value);
        if (!input?.value.trim() || !Number.isSafeInteger(value) || value < parameter.minimum || value > parameter.maximum)
          throw new Error(`${parameter.label}：请输入 ${parameter.minimum}–${parameter.maximum} 范围内的整数。`);
        request[parameter.key] = value;
      }
      if (script.requiresMiningSettings) {
        if (!miningOres.size) throw new Error('请至少选择一种矿物。');
        request.mining = { ores: [...miningOres], dimension: $('miningDimension').value.trim(),
          baseX: Number($('miningBaseX').value), baseY: Number($('miningBaseY').value), baseZ: Number($('miningBaseZ').value),
          minY: Number($('miningMinY').value), maxY: Number($('miningMaxY').value), storageRadius: Number($('miningStorageRadius').value) };
      }
      const result = await api('/api/scripts', { method: 'POST', body: JSON.stringify(request) });
      if (result.ok === false) throw new Error(result.error || '无法启动脚本');
      if (session === miningSession) showFeedback('scriptFeedback', `本地脚本已启动。${accountControlNotice(state.data)}`, true);
      await refresh();
    } catch (error) { if (session === miningSession) showFeedback('scriptFeedback', error.message); }
    finally { state.pending.delete('script'); if (state.data) renderControls(state.data, state.data.task); }
  });
  $('scriptKind').addEventListener('change', scriptKindChanged);
  $('pauseScript').addEventListener('click', () => $('pauseTask').click());
  $('stopScript').addEventListener('click', emergencyStop);
  $('switchScriptMode').addEventListener('click', async () => {
    try {
      const result = await api('/api/execution-mode', { method: 'POST', body: JSON.stringify({ mode: state.data?.executionMode === 'script' ? 'llm' : 'script' }) });
      if (result.ok === false) throw new Error(result.error || '无法切换模式');
      render(result); showFeedback('scriptFeedback', '模式已切换。', true);
    } catch (error) { showFeedback('scriptFeedback', error.message); }
  });
  $('confirmTask').addEventListener('click', confirmTask);
  $('stopTask').addEventListener('click', emergencyStop);
  $('pauseTask').addEventListener('click', togglePause);
  $('queueMessage').addEventListener('click', () => {
    if (!$('queueMessage').disabled && $('taskForm').reportValidity()) submitTask(null, true);
  });
  function showContext(visible) {
    $('contextPanel').hidden = !visible;
    $('toggleContext').setAttribute('aria-expanded', String(visible));
  }
  $('toggleContext').addEventListener('click', () => showContext($('contextPanel').hidden));
  $('composerContext').addEventListener('click', () => showContext($('contextPanel').hidden));
  $('closeContext').addEventListener('click', () => { showContext(false); $('toggleContext').focus(); });
  document.addEventListener('keydown', (event) => {
    if (event.key === 'Escape' && !$('contextPanel').hidden) { showContext(false); $('toggleContext').focus(); }
  });
  $('latestMessages').addEventListener('click', scrollConversation);
  $('conversationLog').addEventListener('scroll', () => {
    const log = $('conversationLog');
    if (log.scrollHeight - log.scrollTop - log.clientHeight < 64) {
      state.unreadIds.clear();
      state.unread = 0;
      $('latestMessages').hidden = true;
    }
  });
  $('reconnect').addEventListener('click', () => { if (state.authExpired) location.reload(); else refresh(); });
  $('configForm').addEventListener('input', () => {
    state.configDirty = true;
    $('configDirty').textContent = '有未应用的修改';
    showFeedback('configFeedback', '');
  });
  $('configForm').addEventListener('change', (event) => {
    if (event.target.id === 'clientPreset') return;
    state.configDirty = true;
    $('configDirty').textContent = '有未保存的模型修改';
    showFeedback('configFeedback', '');
  });
  $('clientPreset').addEventListener('change', applyClientPreset);
  ['profile', 'ua', 'title', 'referer', 'extraHeaderName', 'extraHeaderValue'].forEach((id) => {
    $(id).addEventListener('input', detectClientPreset);
  });
  $('dismissToast').addEventListener('click', () => { $('toast').hidden = true; });
  window.addEventListener('hashchange', navigate);
  function resizeComposer() {
    const input = $('goal');
    const lines = Math.max(1, Math.min(6, Math.ceil(input.scrollHeight / 24)));
    input.dataset.size = String(lines);
  }
  $('goal').addEventListener('input', resizeComposer);
  $('goal').addEventListener('keydown', (event) => {
    if (event.key === 'Enter' && !event.shiftKey && !event.isComposing && event.keyCode !== 229) {
      event.preventDefault();
      if (!$('submitTask').disabled && $('taskForm').reportValidity()) {
        if (event.ctrlKey || event.metaKey) submitTask(null, true);
        else $('taskForm').requestSubmit();
      }
    }
  });
  $('dataConsentDialog').addEventListener('close', () => {
    if ($('dataConsentDialog').returnValue !== 'allow') { $('goal').focus(); return; }
    state.consentEndpoint = state.requestedConsentEndpoint;
    $('goal').focus();
    submitTask(null, state.consentQueued);
  });
  navigate();
  refresh();
  window.setInterval(refresh, 1500);
  window.setInterval(refreshActivityClocks, 1000);
})();
