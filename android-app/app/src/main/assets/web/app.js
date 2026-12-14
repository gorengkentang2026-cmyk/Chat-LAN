(() => {
  const deviceId = localStorage.getItem('chatlan_devid') || ('dev_' + Math.random().toString(36).slice(2, 12));
  localStorage.setItem('chatlan_devid', deviceId);

  const userId = localStorage.getItem('chatlan_uid') || ('web_' + Math.random().toString(36).slice(2, 10));
  localStorage.setItem('chatlan_uid', userId);

  let firstName = localStorage.getItem('chatlan_fname') || '';
  let lastName = localStorage.getItem('chatlan_lname') || '';
  let accountRegistered = localStorage.getItem('chatlan_registered') === '1';
  let myName = (firstName + ' ' + lastName).trim();
  let myAvatarUrl = localStorage.getItem('chatlan_avatar') || '';

  let pendingImageUrl = '';
  let pendingVideoUrl = '';
  let replyTarget = null; // { id, name, text }
  let ws = null;
  let typingTimer = null;
  let isTyping = false;

  let activeRoomId = 'general';
  let activeTargetUserId = '';
  let groupsListData = JSON.parse(localStorage.getItem('chatlan_groups') || 'null') || [{ id: 'general', name: 'ALL USER ROOM' }];
  let usersListData = [];
  const messagesByRoom = JSON.parse(localStorage.getItem('chatlan_history') || '{}');
  const unreadByRoom = {};

  function saveLocalHistory() {
    try {
      localStorage.setItem('chatlan_history', JSON.stringify(messagesByRoom));
      localStorage.setItem('chatlan_groups', JSON.stringify(groupsListData));
    } catch {}
  }

  const STICKERS = ['😎', '🥳', '🔥', '🚀', '❤️', '😂', '😭', '🤯', '👍', '👏', '🙌', '💯', '🤩', '😴', '🤖', '🎉'];
  const REACTION_EMOJIS = ['👍', '❤️', '😂', '😮', '😢', '🔥'];

  // Elements
  const toastBanner = document.getElementById('toastBanner');
  const setupModal = document.getElementById('setupModal');
  const appShell = document.getElementById('appShell');
  const setupAvatarInput = document.getElementById('setupAvatarInput');
  const setupAvatarPreview = document.getElementById('setupAvatarPreview');
  const setupAvatarPlaceholder = document.getElementById('setupAvatarPlaceholder');
  const firstNameInput = document.getElementById('firstNameInput');
  const lastNameInput = document.getElementById('lastNameInput');
  const accountLockNotice = document.getElementById('accountLockNotice');
  const joinBtn = document.getElementById('joinBtn');

  const sidebar = document.getElementById('sidebar');
  const openSidebarBtn = document.getElementById('openSidebarBtn');
  const closeSidebarBtn = document.getElementById('closeSidebarBtn');
  const connectionStatus = document.getElementById('connectionStatus');
  const myAvatarWrap = document.getElementById('myAvatarWrap');
  const myDisplayName = document.getElementById('myDisplayName');
  const serverAddressText = document.getElementById('serverAddressText');
  const copyUrlBtn = document.getElementById('copyUrlBtn');
  const onlineCountBadge = document.getElementById('onlineCountBadge');
  const onlineUsersList = document.getElementById('onlineUsersList');
  const groupsListEl = document.getElementById('groupsList');
  const openCreateGroupBtn = document.getElementById('openCreateGroupBtn');
  const createGroupModal = document.getElementById('createGroupModal');
  const newGroupNameInput = document.getElementById('newGroupNameInput');
  const groupAvatarInput = document.getElementById('groupAvatarInput');
  const groupAvatarPreview = document.getElementById('groupAvatarPreview');
  const groupAvatarPlaceholder = document.getElementById('groupAvatarPlaceholder');
  const cancelCreateGroupBtn = document.getElementById('cancelCreateGroupBtn');
  const confirmCreateGroupBtn = document.getElementById('confirmCreateGroupBtn');
  const activeRoomTitle = document.getElementById('activeRoomTitle');
  const clearChatBtn = document.getElementById('clearChatBtn');
  const openWebSettingsBtn = document.getElementById('openWebSettingsBtn');
  const webSettingsModal = document.getElementById('webSettingsModal');
  const toggleThemeBtn = document.getElementById('toggleThemeBtn');
  const toggleLangBtn = document.getElementById('toggleLangBtn');
  const closeWebSettingsBtn = document.getElementById('closeWebSettingsBtn');

  let pendingGroupAvatarUrl = '';
  let currentTheme = localStorage.getItem('chatlan_theme') || 'dark';
  let currentLang = localStorage.getItem('chatlan_lang') || 'id';

  function applyThemeAndLang() {
    if (currentTheme === 'light') {
      document.documentElement.setAttribute('data-theme', 'light');
    } else {
      document.documentElement.removeAttribute('data-theme');
    }
    const en = currentLang === 'en';
    toggleThemeBtn.textContent = currentTheme === 'light'
      ? (en ? '☀️ Light Mode (Click for Dark)' : '☀️ Light Mode (Klik untuk Dark)')
      : (en ? '🌙 Dark Mode (Click for Light)' : '🌙 Dark Mode (Klik untuk Light)');
    toggleLangBtn.textContent = en
      ? '🌐 Language: English (Click for Indonesian)'
      : '🌐 Bahasa: Indonesia (Klik untuk English)';
    document.getElementById('webSettingsTitle').textContent = en ? 'Settings' : 'Pengaturan';
    closeWebSettingsBtn.textContent = en ? 'Close' : 'Tutup';
    openCreateGroupBtn.textContent = en ? '+ New Group' : '+ Buat Grup';
    messageInput.placeholder = en ? 'Type a message, sticker, or media...' : 'Ketik pesan, stiker, atau pilih foto/video...';
  }
  applyThemeAndLang();

  const messagesContainer = document.getElementById('messagesContainer');
  const typingIndicator = document.getElementById('typingIndicator');
  const chatForm = document.getElementById('chatForm');
  const messageInput = document.getElementById('messageInput');
  const attachImageBtn = document.getElementById('attachImageBtn');
  const chatImageInput = document.getElementById('chatImageInput');
  const stickerBtn = document.getElementById('stickerBtn');
  const stickerPanel = document.getElementById('stickerPanel');
  const mentionPopup = document.getElementById('mentionPopup');

  const replyBar = document.getElementById('replyBar');
  const replyTargetName = document.getElementById('replyTargetName');
  const replyTargetText = document.getElementById('replyTargetText');
  const cancelReplyBtn = document.getElementById('cancelReplyBtn');

  const imagePreviewBar = document.getElementById('imagePreviewBar');
  const pendingImageThumb = document.getElementById('pendingImageThumb');
  const pendingVideoThumb = document.getElementById('pendingVideoThumb');
  const pendingMediaCaption = document.getElementById('pendingMediaCaption');
  const removePendingImgBtn = document.getElementById('removePendingImgBtn');

  const lightboxModal = document.getElementById('lightboxModal');
  const lightboxImg = document.getElementById('lightboxImg');
  const closeLightboxBtn = document.getElementById('closeLightboxBtn');

  const editProfileBtn = document.getElementById('editProfileBtn');
  const editProfileModal = document.getElementById('editProfileModal');
  const editAvatarInput = document.getElementById('editAvatarInput');
  const editAvatarPreview = document.getElementById('editAvatarPreview');
  const editAvatarPlaceholder = document.getElementById('editAvatarPlaceholder');
  const cancelEditBtn = document.getElementById('cancelEditBtn');
  const saveEditBtn = document.getElementById('saveEditBtn');

  let tempEditAvatarUrl = '';

  // Initialize saved 1-device-1-account profile
  if (accountRegistered) {
    firstNameInput.value = firstName;
    lastNameInput.value = lastName;
    firstNameInput.disabled = true;
    lastNameInput.disabled = true;
    accountLockNotice.classList.remove('hidden');
  }
  if (myAvatarUrl) {
    setupAvatarPreview.src = myAvatarUrl;
    setupAvatarPreview.classList.remove('hidden');
    setupAvatarPlaceholder.classList.add('hidden');
  }
  serverAddressText.textContent = window.location.origin;

  // Build Sticker Panel
  STICKERS.forEach((st) => {
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'sticker-item';
    btn.textContent = st;
    btn.addEventListener('click', () => {
      if (!ws || ws.readyState !== WebSocket.OPEN) return;
      sendChatPayload({ sticker: st });
      stickerPanel.classList.add('hidden');
    });
    stickerPanel.appendChild(btn);
  });

  stickerBtn.addEventListener('click', () => {
    stickerPanel.classList.toggle('hidden');
  });

  function showToast(text) {
    toastBanner.textContent = text;
    toastBanner.classList.remove('hidden');
    clearTimeout(toastBanner._t);
    toastBanner._t = setTimeout(() => toastBanner.classList.add('hidden'), 3500);
  }

  function notifyNewMessage(msg) {
    if (msg.userId === userId) return;
    const preview = msg.sticker
      ? `Mengirim stiker ${msg.sticker}`
      : (msg.videoUrl ? 'Mengirim video' : (msg.imageUrl ? 'Mengirim foto' : msg.text));
    if (document.hidden && 'Notification' in window && Notification.permission === 'granted') {
      new Notification(`Chat LAN — ${msg.name}`, { body: preview });
    } else if (msg.roomId !== activeRoomId) {
      showToast(`💬 ${msg.name}: ${preview}`);
    }
  }

  async function compressAndUploadImage(file, maxSize = 1080) {
    const dataUrl = await new Promise((resolve, reject) => {
      const reader = new FileReader();
      reader.onload = () => resolve(reader.result);
      reader.onerror = reject;
      reader.readAsDataURL(file);
    });

    const img = await new Promise((resolve, reject) => {
      const i = new Image();
      i.onload = () => resolve(i);
      i.onerror = reject;
      i.src = dataUrl;
    });

    let { width, height } = img;
    if (width > maxSize || height > maxSize) {
      if (width > height) {
        height = Math.round((height * maxSize) / width);
        width = maxSize;
      } else {
        width = Math.round((width * maxSize) / height);
        height = maxSize;
      }
    }

    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    canvas.getContext('2d').drawImage(img, 0, 0, width, height);
    const compressedBase64 = canvas.toDataURL('image/jpeg', 0.82).split(',')[1];

    const res = await fetch('/api/upload', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ ext: 'jpg', data: compressedBase64 })
    });
    if (!res.ok) throw new Error('Upload gagal');
    return (await res.json()).url;
  }

  async function uploadVideoFile(file) {
    const ext = (file.name.split('.').pop() || 'mp4').toLowerCase();
    const res = await fetch(`/api/upload-raw?ext=${encodeURIComponent(ext)}`, {
      method: 'POST',
      body: file
    });
    if (!res.ok) throw new Error('Upload video gagal');
    return (await res.json()).url;
  }

  function renderAvatarElement(container, name, avatarUrl) {
    container.innerHTML = '';
    if (avatarUrl) {
      const img = document.createElement('img');
      img.src = avatarUrl;
      img.alt = name || 'User';
      img.onerror = () => { container.textContent = (name || '?').charAt(0).toUpperCase(); };
      container.appendChild(img);
    } else {
      container.textContent = (name || '?').charAt(0).toUpperCase();
    }
  }

  function formatTime(ts) {
    return new Date(ts || Date.now()).toLocaleTimeString('id-ID', { hour: '2-digit', minute: '2-digit' });
  }

  function appendSystemMessage(text) {
    const div = document.createElement('div');
    div.className = 'system-msg';
    div.textContent = text;
    messagesContainer.appendChild(div);
    messagesContainer.scrollTop = messagesContainer.scrollHeight;
  }

  function renderReactionsInto(container, msg) {
    container.innerHTML = '';
    const reactions = msg.reactions || {};
    Object.keys(reactions).forEach((emoji) => {
      const uids = reactions[emoji] || [];
      if (uids.length === 0) return;
      const pill = document.createElement('button');
      pill.type = 'button';
      pill.className = `reaction-pill ${uids.includes(userId) ? 'mine' : ''}`;
      pill.textContent = `${emoji} ${uids.length}`;
      pill.addEventListener('click', () => sendReaction(msg.id, msg.roomId || activeRoomId, emoji));
      container.appendChild(pill);
    });
  }

  function sendReaction(messageId, roomId, emoji) {
    if (!ws || ws.readyState !== WebSocket.OPEN) return;
    ws.send(JSON.stringify({ type: 'react_message', messageId, roomId, emoji }));
  }

  function setReplyTarget(msg) {
    const snippet = msg.sticker
      ? `Stiker ${msg.sticker}`
      : (msg.videoUrl ? '🎥 Video' : (msg.imageUrl ? '📷 Foto' : msg.text));
    replyTarget = { id: msg.id, name: msg.name || 'User', text: snippet };
    replyTargetName.textContent = replyTarget.name;
    replyTargetText.textContent = replyTarget.text;
    replyBar.classList.remove('hidden');
    messageInput.focus();
  }

  cancelReplyBtn.addEventListener('click', () => {
    replyTarget = null;
    replyBar.classList.add('hidden');
  });

  function appendChatMessage(msg) {
    const isMe = msg.userId === userId;
    const row = document.createElement('div');
    row.className = `msg-row ${isMe ? 'sent' : 'received'}`;
    row.dataset.msgId = msg.id;

    const avatar = document.createElement('div');
    avatar.className = 'avatar-circle small';
    renderAvatarElement(avatar, msg.name, msg.avatarUrl);

    const wrap = document.createElement('div');
    wrap.className = 'msg-wrap';

    const bubble = document.createElement('div');
    bubble.className = 'msg-bubble';

    if (!isMe) {
      const sender = document.createElement('div');
      sender.className = 'msg-sender';
      sender.textContent = msg.name || 'Anonim';
      bubble.appendChild(sender);
    }

    if (msg.replyToId && msg.replyToText) {
      const quote = document.createElement('div');
      quote.className = 'msg-quote';
      const qn = document.createElement('div');
      qn.className = 'msg-quote-name';
      qn.textContent = msg.replyToName || 'User';
      const qt = document.createElement('div');
      qt.className = 'msg-quote-text';
      qt.textContent = msg.replyToText;
      quote.appendChild(qn);
      quote.appendChild(qt);
      bubble.appendChild(quote);
    }

    if (msg.sticker) {
      const stEl = document.createElement('div');
      stEl.className = 'msg-sticker';
      stEl.textContent = msg.sticker;
      bubble.appendChild(stEl);
    }

    if (msg.text) {
      const textEl = document.createElement('div');
      textEl.className = 'msg-text';
      const parts = msg.text.split(/(@[^\s@#]+(?:\s+[^\s@#]+)?)/g);
      parts.forEach((part) => {
        if (part.startsWith('@') && part.length > 1) {
          const span = document.createElement('span');
          span.className = 'mention-highlight';
          span.textContent = part;
          textEl.appendChild(span);
        } else {
          textEl.appendChild(document.createTextNode(part));
        }
      });
      bubble.appendChild(textEl);
    }

    if (msg.imageUrl) {
      const img = document.createElement('img');
      img.className = 'msg-image';
      img.src = msg.imageUrl;
      img.alt = 'Foto';
      img.loading = 'lazy';
      img.addEventListener('click', () => {
        lightboxImg.src = msg.imageUrl;
        lightboxModal.classList.remove('hidden');
      });
      bubble.appendChild(img);
    }

    if (msg.videoUrl) {
      const vid = document.createElement('video');
      vid.className = 'msg-video';
      vid.src = msg.videoUrl;
      vid.controls = true;
      vid.playsInline = true;
      bubble.appendChild(vid);
    }

    const timeEl = document.createElement('div');
    timeEl.className = 'msg-time';
    timeEl.textContent = formatTime(msg.timestamp);
    bubble.appendChild(timeEl);

    const reactionsRow = document.createElement('div');
    reactionsRow.className = 'reactions-row';
    renderReactionsInto(reactionsRow, msg);

    const actionsRow = document.createElement('div');
    actionsRow.className = 'msg-actions';

    const replyBtn = document.createElement('button');
    replyBtn.type = 'button';
    replyBtn.className = 'msg-action-btn';
    replyBtn.textContent = '↩ Balas';
    replyBtn.addEventListener('click', () => setReplyTarget(msg));
    actionsRow.appendChild(replyBtn);

    const reactBtn = document.createElement('button');
    reactBtn.type = 'button';
    reactBtn.className = 'msg-action-btn';
    reactBtn.textContent = '😊 Reaksi';

    const picker = document.createElement('div');
    picker.className = 'reaction-picker hidden';
    REACTION_EMOJIS.forEach((em) => {
      const eb = document.createElement('button');
      eb.type = 'button';
      eb.textContent = em;
      eb.addEventListener('click', () => {
        sendReaction(msg.id, msg.roomId || activeRoomId, em);
        picker.classList.add('hidden');
      });
      picker.appendChild(eb);
    });
    reactBtn.addEventListener('click', () => picker.classList.toggle('hidden'));
    actionsRow.appendChild(reactBtn);

    if (isMe) {
      const delBtn = document.createElement('button');
      delBtn.type = 'button';
      delBtn.className = 'msg-action-btn';
      delBtn.textContent = currentLang === 'en' ? '🗑 Delete' : '🗑 Hapus';
      delBtn.addEventListener('click', () => {
        const ok = confirm(currentLang === 'en' ? 'Delete this message?' : 'Yakin ingin menghapus pesan ini?');
        if (ok && ws && ws.readyState === WebSocket.OPEN) {
          ws.send(JSON.stringify({ type: 'delete_message', messageId: msg.id, roomId: msg.roomId || activeRoomId }));
        }
      });
      actionsRow.appendChild(delBtn);
    }

    wrap.appendChild(bubble);
    wrap.appendChild(reactionsRow);
    wrap.appendChild(actionsRow);
    wrap.appendChild(picker);

    row.appendChild(avatar);
    row.appendChild(wrap);
    messagesContainer.appendChild(row);
    messagesContainer.scrollTop = messagesContainer.scrollHeight;
  }

  function getDmRoomId(u1, u2) {
    return 'dm_' + [u1, u2].sort().join('__');
  }

  function renderGroups() {
    groupsListEl.innerHTML = '';
    groupsListData.forEach((g) => {
      const row = document.createElement('div');
      row.className = `group-row ${activeRoomId === g.id ? 'active' : ''}`;

      const left = document.createElement('div');
      left.style.cssText = 'display:flex;align-items:center;gap:8px;min-width:0;flex:1;';

      if (g.avatarUrl) {
        const av = document.createElement('div');
        av.className = 'avatar-circle small';
        av.style.cssText = 'width:26px;height:26px;';
        renderAvatarElement(av, g.name, g.avatarUrl);
        left.appendChild(av);
      }

      const label = document.createElement('span');
      label.style.cssText = 'overflow:hidden;text-overflow:ellipsis;white-space:nowrap;';
      label.textContent = g.avatarUrl ? g.name : `# ${g.name}`;
      left.appendChild(label);
      row.appendChild(left);

      const right = document.createElement('div');
      right.style.cssText = 'display:flex;align-items:center;gap:6px;';

      const unread = unreadByRoom[g.id] || 0;
      if (unread > 0 && activeRoomId !== g.id) {
        const badge = document.createElement('span');
        badge.className = 'unread-badge';
        badge.textContent = unread;
        right.appendChild(badge);
      }

      if (g.id !== 'general') {
        const delG = document.createElement('button');
        delG.type = 'button';
        delG.textContent = '🗑';
        delG.title = currentLang === 'en' ? 'Delete Group' : 'Hapus Grup';
        delG.style.cssText = 'border:none;background:transparent;cursor:pointer;font-size:12px;opacity:0.7;';
        delG.addEventListener('click', (ev) => {
          ev.stopPropagation();
          const ok = confirm(
            currentLang === 'en'
              ? `Delete group "${g.name}" and all its messages?`
              : `Yakin ingin menghapus grup "${g.name}" beserta riwayat chatnya?`
          );
          if (ok && ws && ws.readyState === WebSocket.OPEN) {
            ws.send(JSON.stringify({ type: 'delete_group', groupId: g.id }));
          }
        });
        right.appendChild(delG);
      }

      row.appendChild(right);
      row.addEventListener('click', () => {
        switchRoom(g.id, `# ${g.name}`, 'Grup WiFi bersama', '');
        sidebar.classList.remove('open');
      });
      groupsListEl.appendChild(row);
    });
  }

  function switchRoom(roomId, title, subtitle, targetUserId) {
    activeRoomId = roomId;
    activeTargetUserId = targetUserId || '';
    unreadByRoom[roomId] = 0;
    activeRoomTitle.textContent = title;
    typingIndicator.textContent = subtitle;

    messagesContainer.innerHTML = '';
    const list = messagesByRoom[roomId] || [];
    if (list.length === 0) {
      const banner = document.createElement('div');
      banner.className = 'welcome-banner';
      banner.innerHTML = `<div class="welcome-icon">${roomId.startsWith('dm_') ? '🔒' : '⚡'}</div>
        <h4>${roomId.startsWith('dm_') ? 'Chat Privat (DM)' : title}</h4>
        <p>${roomId.startsWith('dm_') ? 'Pesan di sini hanya terlihat oleh Anda berdua.' : 'Kirim pesan, foto, video, atau stiker langsung lewat WiFi lokal.'}</p>`;
      messagesContainer.appendChild(banner);
    } else {
      list.forEach((m) => {
        if (m.type === 'system') appendSystemMessage(m.text);
        else appendChatMessage(m);
      });
    }
    renderGroups();
    renderOnlineUsers(usersListData);
  }

  function renderOnlineUsers(users) {
    usersListData = users;
    onlineCountBadge.textContent = users.length;
    onlineUsersList.innerHTML = '';
    users.forEach((u) => {
      const isMe = u.userId === userId;
      const dmId = isMe ? '' : getDmRoomId(userId, u.userId);
      const row = document.createElement('div');
      row.className = `user-row ${!isMe && activeRoomId === dmId ? 'active' : ''}`;

      const av = document.createElement('div');
      av.className = 'avatar-circle small';
      renderAvatarElement(av, u.name, u.avatarUrl);

      const meta = document.createElement('div');
      meta.className = 'user-row-meta';

      const name = document.createElement('div');
      name.className = 'user-row-name';
      name.textContent = isMe ? `${u.name} (Anda)` : u.name;

      const plat = document.createElement('div');
      plat.className = 'user-row-platform';
      plat.textContent = isMe
        ? (u.platform === 'android' ? '📱 Android' : '🌐 Web Browser')
        : (u.platform === 'android' ? '📱 Android • Ketuk untuk DM' : '🌐 Web • Ketuk untuk DM');

      meta.appendChild(name);
      meta.appendChild(plat);
      row.appendChild(av);
      row.appendChild(meta);

      if (!isMe) {
        const unread = unreadByRoom[dmId] || 0;
        if (unread > 0 && activeRoomId !== dmId) {
          const badge = document.createElement('span');
          badge.className = 'unread-badge';
          badge.textContent = unread;
          row.appendChild(badge);
        }
        row.addEventListener('click', () => {
          switchRoom(dmId, `🔒 ${u.name}`, 'Chat Privat 1-on-1', u.userId);
          sidebar.classList.remove('open');
        });
      }

      onlineUsersList.appendChild(row);
    });
  }

  function connectWebSocket() {
    const proto = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
    ws = new WebSocket(`${proto}//${window.location.host}/ws`);

    ws.onopen = () => {
      connectionStatus.textContent = 'Terhubung WiFi';
      connectionStatus.className = 'status-pill online';
      ws.send(JSON.stringify({
        type: 'join',
        userId,
        deviceId,
        name: myName,
        avatarUrl: myAvatarUrl,
        platform: 'web'
      }));
    };

    ws.onmessage = (event) => {
      try {
        const data = JSON.parse(event.data);
        if (data.type === 'error') {
          alert(data.message);
        } else if (data.type === 'history') {
          (data.messages || []).forEach((m) => {
            const rId = m.roomId || 'general';
            if (!messagesByRoom[rId]) messagesByRoom[rId] = [];
            if (!m.id || !messagesByRoom[rId].some((x) => x.id === m.id)) {
              messagesByRoom[rId].push(m);
            }
          });
          if (data.groups && data.groups.length > 0) {
            groupsListData = data.groups;
          }
          saveLocalHistory();
          usersListData = data.users || [];
          switchRoom(
            activeRoomId,
            activeRoomId === 'general' ? 'ALL USER ROOM' : activeRoomTitle.textContent,
            activeRoomId.startsWith('dm_') ? 'Chat Privat 1-on-1' : 'Semua perangkat di WiFi ini dapat bergabung',
            activeTargetUserId
          );
        } else if (data.type === 'groups') {
          groupsListData = data.groups || [];
          saveLocalHistory();
          renderGroups();
        } else if (data.type === 'delete_group') {
          const gId = data.groupId;
          groupsListData = groupsListData.filter((g) => g.id !== gId);
          delete messagesByRoom[gId];
          saveLocalHistory();
          if (activeRoomId === gId) {
            switchRoom('general', 'ALL USER ROOM', 'Semua perangkat di WiFi ini dapat bergabung', '');
          } else {
            renderGroups();
          }
        } else if (data.type === 'users') {
          renderOnlineUsers(data.users || []);
        } else if (data.type === 'chat') {
          const rId = data.roomId || 'general';
          if (!messagesByRoom[rId]) messagesByRoom[rId] = [];
          if (!data.id || !messagesByRoom[rId].some((x) => x.id === data.id)) {
            messagesByRoom[rId].push(data);
            saveLocalHistory();
          }
          if (rId === activeRoomId) {
            appendChatMessage(data);
          } else {
            unreadByRoom[rId] = (unreadByRoom[rId] || 0) + 1;
            renderGroups();
            renderOnlineUsers(usersListData);
          }
          notifyNewMessage(data);
        } else if (data.type === 'delete_message') {
          const rId = data.roomId || 'general';
          if (messagesByRoom[rId]) {
            messagesByRoom[rId] = messagesByRoom[rId].filter((m) => m.id !== data.messageId);
            saveLocalHistory();
          }
          const el = messagesContainer.querySelector(`[data-msg-id="${data.messageId}"]`);
          if (el) el.remove();
        } else if (data.type === 'react_message') {
          const rId = data.roomId || 'general';
          const targetMsg = (messagesByRoom[rId] || []).find((m) => m.id === data.messageId);
          if (targetMsg) {
            targetMsg.reactions = data.reactions || {};
            saveLocalHistory();
          }
          const el = messagesContainer.querySelector(`[data-msg-id="${data.messageId}"] .reactions-row`);
          if (el && targetMsg) renderReactionsInto(el, targetMsg);
        } else if (data.type === 'system') {
          if (!messagesByRoom['general']) messagesByRoom['general'] = [];
          messagesByRoom['general'].push(data);
          if (activeRoomId === 'general') {
            appendSystemMessage(data.text);
          }
        } else if (data.type === 'typing') {
          const rId = data.roomId || 'general';
          if (data.userId !== userId && rId === activeRoomId) {
            typingIndicator.textContent = data.isTyping
              ? `${data.name} sedang mengetik...`
              : (activeRoomId.startsWith('dm_') ? 'Chat Privat 1-on-1' : 'Semua perangkat di WiFi ini dapat bergabung');
          }
        }
      } catch (e) {
        console.error(e);
      }
    };

    ws.onclose = () => {
      connectionStatus.textContent = 'Menghubungkan ulang...';
      connectionStatus.className = 'status-pill offline';
      setTimeout(connectWebSocket, 2500);
    };
  }

  setupAvatarInput.addEventListener('change', async (e) => {
    const file = e.target.files[0];
    if (!file) return;
    try {
      const url = await compressAndUploadImage(file, 400);
      myAvatarUrl = url;
      localStorage.setItem('chatlan_avatar', url);
      setupAvatarPreview.src = url;
      setupAvatarPreview.classList.remove('hidden');
      setupAvatarPlaceholder.classList.add('hidden');
    } catch {
      alert('Gagal mengunggah foto profil.');
    }
  });

  function enterRoom() {
    const fn = firstNameInput.value.trim();
    const ln = lastNameInput.value.trim();
    if (!fn) {
      firstNameInput.focus();
      return;
    }
    firstName = fn;
    lastName = ln;
    myName = (fn + ' ' + ln).trim();
    localStorage.setItem('chatlan_fname', firstName);
    localStorage.setItem('chatlan_lname', lastName);
    localStorage.setItem('chatlan_registered', '1');

    if ('Notification' in window && Notification.permission === 'default') {
      Notification.requestPermission();
    }

    myDisplayName.textContent = myName;
    renderAvatarElement(myAvatarWrap, myName, myAvatarUrl);
    setupModal.classList.add('hidden');
    appShell.classList.remove('hidden');
    connectWebSocket();
  }

  joinBtn.addEventListener('click', enterRoom);
  lastNameInput.addEventListener('keydown', (e) => {
    if (e.key === 'Enter') enterRoom();
  });

  // Jika sudah pernah daftar, langsung masuk ke beranda chat tanpa login ulang
  if (accountRegistered && myName) {
    enterRoom();
  }

  attachImageBtn.addEventListener('click', () => chatImageInput.click());
  chatImageInput.addEventListener('change', async (e) => {
    const file = e.target.files[0];
    if (!file) return;
    await handleMediaFile(file);
    chatImageInput.value = '';
  });

  async function handleMediaFile(file) {
    try {
      pendingImageUrl = '';
      pendingVideoUrl = '';
      pendingImageThumb.classList.add('hidden');
      pendingVideoThumb.classList.add('hidden');
      imagePreviewBar.classList.remove('hidden');

      if (file.type.startsWith('video/')) {
        pendingVideoThumb.src = URL.createObjectURL(file);
        pendingVideoThumb.classList.remove('hidden');
        pendingMediaCaption.textContent = 'Mengunggah video...';
        pendingVideoUrl = await uploadVideoFile(file);
        pendingMediaCaption.textContent = 'Video siap dikirim';
      } else {
        pendingImageThumb.src = URL.createObjectURL(file);
        pendingImageThumb.classList.remove('hidden');
        pendingMediaCaption.textContent = 'Mengunggah foto...';
        pendingImageUrl = await compressAndUploadImage(file, 1080);
        pendingMediaCaption.textContent = 'Foto siap dikirim';
      }
    } catch {
      alert('Gagal mengunggah media.');
      imagePreviewBar.classList.add('hidden');
      pendingImageUrl = '';
      pendingVideoUrl = '';
    }
  }

  messageInput.addEventListener('paste', async (e) => {
    const items = e.clipboardData?.items || [];
    for (const item of items) {
      if (item.type.startsWith('image/')) {
        const file = item.getAsFile();
        if (file) await handleMediaFile(file);
      }
    }
  });

  removePendingImgBtn.addEventListener('click', () => {
    pendingImageUrl = '';
    pendingVideoUrl = '';
    imagePreviewBar.classList.add('hidden');
  });

  function sendChatPayload({ text = '', sticker = '' }) {
    if (!ws || ws.readyState !== WebSocket.OPEN) return;
    ws.send(JSON.stringify({
      type: 'chat',
      roomId: activeRoomId,
      targetUserId: activeTargetUserId,
      userId,
      name: myName,
      avatarUrl: myAvatarUrl,
      text,
      imageUrl: pendingImageUrl,
      videoUrl: pendingVideoUrl,
      sticker,
      replyToId: replyTarget ? replyTarget.id : '',
      replyToName: replyTarget ? replyTarget.name : '',
      replyToText: replyTarget ? replyTarget.text : '',
      timestamp: Date.now()
    }));
    replyTarget = null;
    replyBar.classList.add('hidden');
  }

  chatForm.addEventListener('submit', (e) => {
    e.preventDefault();
    const text = messageInput.value.trim();
    if (!text && !pendingImageUrl && !pendingVideoUrl) return;
    sendChatPayload({ text });
    messageInput.value = '';
    pendingImageUrl = '';
    pendingVideoUrl = '';
    imagePreviewBar.classList.add('hidden');
    sendTyping(false);
  });

  function sendTyping(state) {
    if (!ws || ws.readyState !== WebSocket.OPEN || isTyping === state) return;
    isTyping = state;
    ws.send(JSON.stringify({ type: 'typing', roomId: activeRoomId, userId, name: myName, isTyping: state }));
  }

  messageInput.addEventListener('input', () => {
    sendTyping(true);
    clearTimeout(typingTimer);
    typingTimer = setTimeout(() => sendTyping(false), 1800);

    const val = messageInput.value;
    const match = val.match(/(?:^|\s)@([^\s@]*)$/);
    if (match) {
      const q = match[1].toLowerCase();
      const candidates = usersListData.filter((u) => u.userId !== userId && u.name.toLowerCase().includes(q));
      if (candidates.length > 0) {
        mentionPopup.innerHTML = '';
        candidates.forEach((u) => {
          const btn = document.createElement('button');
          btn.type = 'button';
          btn.className = 'mention-item';
          btn.textContent = `@${u.name}`;
          btn.addEventListener('click', () => {
            messageInput.value = val.replace(/@([^\s@]*)$/, `@${u.name} `);
            mentionPopup.classList.add('hidden');
            messageInput.focus();
          });
          mentionPopup.appendChild(btn);
        });
        mentionPopup.classList.remove('hidden');
      } else {
        mentionPopup.classList.add('hidden');
      }
    } else {
      mentionPopup.classList.add('hidden');
    }
  });

  // Create Group Modal + Group Photo Upload
  openCreateGroupBtn.addEventListener('click', () => {
    newGroupNameInput.value = '';
    pendingGroupAvatarUrl = '';
    groupAvatarPreview.classList.add('hidden');
    groupAvatarPlaceholder.classList.remove('hidden');
    createGroupModal.classList.remove('hidden');
    newGroupNameInput.focus();
  });

  groupAvatarInput.addEventListener('change', async (e) => {
    const file = e.target.files[0];
    if (!file) return;
    try {
      pendingGroupAvatarUrl = await compressAndUploadImage(file, 400);
      groupAvatarPreview.src = pendingGroupAvatarUrl;
      groupAvatarPreview.classList.remove('hidden');
      groupAvatarPlaceholder.classList.add('hidden');
    } catch {
      alert('Gagal upload foto grup.');
    }
  });

  cancelCreateGroupBtn.addEventListener('click', () => createGroupModal.classList.add('hidden'));

  function submitCreateGroup() {
    const gName = newGroupNameInput.value.trim();
    if (!gName || !ws || ws.readyState !== WebSocket.OPEN) return;
    ws.send(JSON.stringify({ type: 'create_group', name: gName, avatarUrl: pendingGroupAvatarUrl }));
    createGroupModal.classList.add('hidden');
  }
  confirmCreateGroupBtn.addEventListener('click', submitCreateGroup);
  newGroupNameInput.addEventListener('keydown', (e) => { if (e.key === 'Enter') submitCreateGroup(); });

  // Clear Chat History with Confirmation
  clearChatBtn.addEventListener('click', () => {
    const ok = confirm(
      currentLang === 'en'
        ? 'Clear all chat history in this conversation?'
        : 'Yakin ingin menghapus semua riwayat chat di obrolan ini?'
    );
    if (ok) {
      messagesByRoom[activeRoomId] = [];
      saveLocalHistory();
      switchRoom(activeRoomId, activeRoomTitle.textContent, typingIndicator.textContent, activeTargetUserId);
    }
  });

  // Web Settings (Dark/Light + EN/ID)
  openWebSettingsBtn.addEventListener('click', () => webSettingsModal.classList.remove('hidden'));
  closeWebSettingsBtn.addEventListener('click', () => webSettingsModal.classList.add('hidden'));
  toggleThemeBtn.addEventListener('click', () => {
    currentTheme = currentTheme === 'light' ? 'dark' : 'light';
    localStorage.setItem('chatlan_theme', currentTheme);
    applyThemeAndLang();
  });
  toggleLangBtn.addEventListener('click', () => {
    currentLang = currentLang === 'en' ? 'id' : 'en';
    localStorage.setItem('chatlan_lang', currentLang);
    applyThemeAndLang();
    renderGroups();
  });

  // Edit Profile Photo Modal (1 account per device, photo editable)
  editProfileBtn.addEventListener('click', () => {
    tempEditAvatarUrl = myAvatarUrl;
    if (tempEditAvatarUrl) {
      editAvatarPreview.src = tempEditAvatarUrl;
      editAvatarPreview.classList.remove('hidden');
      editAvatarPlaceholder.classList.add('hidden');
    } else {
      editAvatarPreview.classList.add('hidden');
      editAvatarPlaceholder.classList.remove('hidden');
    }
    editProfileModal.classList.remove('hidden');
  });

  editAvatarInput.addEventListener('change', async (e) => {
    const file = e.target.files[0];
    if (!file) return;
    try {
      tempEditAvatarUrl = await compressAndUploadImage(file, 400);
      editAvatarPreview.src = tempEditAvatarUrl;
      editAvatarPreview.classList.remove('hidden');
      editAvatarPlaceholder.classList.add('hidden');
    } catch {
      alert('Gagal upload foto profil.');
    }
  });

  cancelEditBtn.addEventListener('click', () => editProfileModal.classList.add('hidden'));
  saveEditBtn.addEventListener('click', () => {
    myAvatarUrl = tempEditAvatarUrl;
    localStorage.setItem('chatlan_avatar', myAvatarUrl);
    renderAvatarElement(myAvatarWrap, myName, myAvatarUrl);
    if (ws && ws.readyState === WebSocket.OPEN) {
      ws.send(JSON.stringify({ type: 'update_profile', userId, name: myName, avatarUrl: myAvatarUrl }));
    }
    editProfileModal.classList.add('hidden');
  });

  openSidebarBtn.addEventListener('click', () => sidebar.classList.add('open'));
  closeSidebarBtn.addEventListener('click', () => sidebar.classList.remove('open'));
  closeLightboxBtn.addEventListener('click', () => lightboxModal.classList.add('hidden'));
  lightboxModal.addEventListener('click', (e) => {
    if (e.target === lightboxModal) lightboxModal.classList.add('hidden');
  });

  copyUrlBtn.addEventListener('click', async () => {
    try {
      await navigator.clipboard.writeText(window.location.origin);
      copyUrlBtn.textContent = 'Disalin!';
      setTimeout(() => (copyUrlBtn.textContent = 'Salin'), 1500);
    } catch {
      copyUrlBtn.textContent = 'Salin manual';
    }
  });
})();
