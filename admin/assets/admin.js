/* GetQuick Admin — UI enhancements */
(function () {
  'use strict';

  /* ===== Toast helper ===== */
  function toast(msg, isErr) {
    const t = document.createElement('div');
    t.className = 'drop-toast' + (isErr ? ' drop-toast--err' : '');
    t.textContent = msg;
    document.body.appendChild(t);
    requestAnimationFrame(() => t.classList.add('show'));
    setTimeout(() => {
      t.classList.remove('show');
      setTimeout(() => t.remove(), 250);
    }, 2400);
  }

  /* ===== LOGIN: PIN keypad + dot display ===== */
  const pin = document.querySelector('#pin-input');
  if (pin) {
    const dotsEl = document.querySelector('#pin-dots');
    const maxLen = 8;
    const minLen = 4;

    const renderDots = (pulseLast) => {
      if (!dotsEl) return;
      const len = pin.value.length;
      const html = [];
      for (let i = 0; i < Math.max(4, len); i++) {
        const on = i < len;
        const pulse = pulseLast && i === len - 1;
        html.push('<span class="pin-dot' + (on ? ' is-on' : '') + (pulse ? ' is-pulse' : '') + '"></span>');
      }
      dotsEl.innerHTML = html.join('');
    };

    pin.addEventListener('input', () => renderDots(false));

    document.querySelectorAll('.keypad button').forEach((b) => {
      b.addEventListener('click', (e) => {
        e.preventDefault();
        const k = b.dataset.k;
        if (k === 'del') pin.value = pin.value.slice(0, -1);
        else if (k === 'clr') pin.value = '';
        else if (/^\d$/.test(k) && pin.value.length < maxLen) pin.value += k;
        renderDots(k && /^\d$/.test(k));
      });
    });

    document.addEventListener('keydown', (e) => {
      // skip when typing in another input or modal is open (modal handles its own)
      if (document.activeElement && document.activeElement.tagName === 'INPUT' && document.activeElement !== pin) return;
      if (document.body.classList.contains('modal-open')) return;
      if (/^\d$/.test(e.key) && pin.value.length < maxLen) {
        pin.value += e.key;
        renderDots(true);
      } else if (e.key === 'Backspace') {
        pin.value = pin.value.slice(0, -1);
        renderDots(false);
      } else if (e.key === 'Enter' && pin.value.length >= minLen) {
        pin.form.submit();
      }
    });

    renderDots(false);
  }

  /* ===== Count-up animations ===== */
  function animateCounts(scope) {
    (scope || document).querySelectorAll('[data-count]:not([data-counted])').forEach((el) => {
      el.dataset.counted = '1';
      const target = parseFloat(el.dataset.count);
      if (isNaN(target)) return;
      const isMoney = el.dataset.format === 'money';
      const dur = 800;
      const start = performance.now();

      const fmt = (n) => isMoney
        ? n.toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
        : Math.round(n).toLocaleString();

      const tick = (now) => {
        const t = Math.min(1, (now - start) / dur);
        const eased = 1 - Math.pow(1 - t, 3);
        el.textContent = fmt(target * eased);
        if (t < 1) requestAnimationFrame(tick);
        else el.textContent = fmt(target);
      };
      requestAnimationFrame(tick);
    });
  }
  animateCounts();

  /* ===== Optimistic toggles + stars + checks ===== */
  function wireRowControls(scope) {
    (scope || document).querySelectorAll('.toggle-btn:not([disabled]):not([data-wired])').forEach((btn) => {
      btn.dataset.wired = '1';
      btn.addEventListener('click', () => btn.classList.toggle('is-on'));
    });
    (scope || document).querySelectorAll('.star-btn:not([data-wired])').forEach((btn) => {
      btn.dataset.wired = '1';
      btn.addEventListener('click', () => {
        btn.classList.toggle('is-on');
        btn.textContent = btn.classList.contains('is-on') ? '★' : '☆';
      });
    });
    (scope || document).querySelectorAll('.check input[type=checkbox]:not([data-wired])').forEach((cb) => {
      cb.dataset.wired = '1';
      cb.addEventListener('change', () => cb.closest('.check').classList.toggle('is-on', cb.checked));
    });
  }
  wireRowControls();

  /* ===== Confirm danger ===== */
  function wireConfirms(scope) {
    (scope || document).querySelectorAll('[data-confirm]:not([data-cwired])').forEach((el) => {
      el.dataset.cwired = '1';
      el.addEventListener('click', (e) => {
        if (!confirm(el.dataset.confirm)) e.preventDefault();
      });
    });
  }
  wireConfirms();

  /* ===== Reusable styled confirm dialog (Confirm / Cancel) ===== */
  let _cdlg = null;
  function adminConfirm(message) {
    return new Promise((resolve) => {
      if (!_cdlg) {
        _cdlg = document.createElement('div');
        _cdlg.className = 'cdlg';
        _cdlg.hidden = true;
        _cdlg.innerHTML =
          '<div class="cdlg__backdrop"></div>' +
          '<div class="cdlg__panel" role="dialog" aria-modal="true">' +
            '<div class="cdlg__msg"></div>' +
            '<div class="cdlg__actions">' +
              '<button type="button" class="btn btn--ghost cdlg__cancel">Cancel</button>' +
              '<button type="button" class="btn cdlg__ok">Confirm</button>' +
            '</div>' +
          '</div>';
        document.body.appendChild(_cdlg);
      }
      const el = _cdlg;
      el.querySelector('.cdlg__msg').textContent = message || 'Apply these changes?';
      el.hidden = false;
      requestAnimationFrame(() => el.classList.add('show'));
      const ok = el.querySelector('.cdlg__ok');
      const cancel = el.querySelector('.cdlg__cancel');
      const backdrop = el.querySelector('.cdlg__backdrop');
      const onKey = (e) => {
        if (e.key === 'Escape') close(false);
        if (e.key === 'Enter') close(true);
      };
      function close(result) {
        el.classList.remove('show');
        setTimeout(() => { el.hidden = true; }, 180);
        ok.onclick = cancel.onclick = backdrop.onclick = null;
        document.removeEventListener('keydown', onKey);
        resolve(result);
      }
      ok.onclick = () => close(true);
      cancel.onclick = () => close(false);
      backdrop.onclick = () => close(false);
      document.addEventListener('keydown', onKey);
      setTimeout(() => ok.focus(), 20);
    });
  }
  window.adminConfirm = adminConfirm;

  /* ===== Dirty-field highlight on .js-edit forms =====
     Uses form.elements so it also tracks controls linked by the `form=` attribute
     (the admin row-edit forms are detached — inputs live in sibling cells). */
  function wireDirty(scope) {
    (scope || document).querySelectorAll('form.js-edit:not([data-dwired])').forEach((form) => {
      form.dataset.dwired = '1';
      const controls = Array.from(form.elements).filter((c) =>
        (c.tagName === 'INPUT' || c.tagName === 'SELECT' || c.tagName === 'TEXTAREA') &&
        c.type !== 'hidden' && c.type !== 'submit' && c.type !== 'button');
      const anyDirty = () => controls.some((c) =>
        (c.type === 'checkbox' ? String(c.checked) : c.value) !== c.dataset.initial);
      controls.forEach((c) => {
        c.dataset.initial = c.type === 'checkbox' ? String(c.checked) : c.value;
        const mark = () => {
          const now = c.type === 'checkbox' ? String(c.checked) : c.value;
          c.classList.toggle('is-dirty', now !== c.dataset.initial);
          form.classList.toggle('is-dirty', anyDirty());
        };
        c.addEventListener('input', mark);
        c.addEventListener('change', mark);
      });
    });
  }
  wireDirty();

  /* ===== Clickable table rows (tr[data-href]) ===== */
  document.querySelectorAll('tr[data-href]').forEach((tr) => {
    tr.style.cursor = 'pointer';
    tr.addEventListener('click', (e) => {
      if (e.target.closest('a, button, input, select, label, .drag-handle')) return;
      window.location.href = tr.dataset.href;
    });
  });

  /* ===== Confirm before submitting .js-confirm forms ===== */
  function wireConfirmForms(scope) {
    (scope || document).querySelectorAll('form.js-confirm:not([data-cfwired])').forEach((form) => {
      form.dataset.cfwired = '1';
      form.addEventListener('submit', (e) => {
        // An edit form with nothing changed submits straight through.
        if (form.classList.contains('js-edit') && !form.classList.contains('is-dirty')) return;
        e.preventDefault();
        adminConfirm(form.dataset.confirmMsg || 'Save these changes?').then((okd) => {
          // form.submit() bypasses this submit handler, so no re-prompt loop.
          if (okd) form.submit();
        });
      });
    });
  }
  wireConfirmForms();

  /* ===== Auto-dismiss flash ===== */
  setTimeout(() => {
    document.querySelectorAll('.flash').forEach((f) => {
      f.style.transition = 'all .35s ease';
      f.style.opacity = '0';
      f.style.transform = 'translateY(-6px)';
      setTimeout(() => f.remove(), 350);
    });
  }, 4000);

  /* ===== Image upload preview ===== */
  function initUploaders(scope) {
    (scope || document).querySelectorAll('[data-uploader]:not([data-uwired])').forEach((up) => {
      up.dataset.uwired = '1';
      const input = up.querySelector('input[type=file]');
      const preview = up.querySelector('.uploader__preview');
      const urlSel = up.dataset.uploaderUrl;
      const urlField = urlSel ? (up.querySelector(urlSel) || document.querySelector(urlSel)) : null;
      if (!input || !preview) return;

      input.addEventListener('change', () => {
        const f = input.files && input.files[0];
        if (!f) return;
        if (!/^image\//.test(f.type)) {
          toast('Please choose an image file', true);
          input.value = '';
          return;
        }
        if (f.size > 5 * 1024 * 1024) {
          toast('Image too large (max 5MB)', true);
          input.value = '';
          return;
        }
        const reader = new FileReader();
        reader.onload = (ev) => {
          preview.style.backgroundImage = `url(${ev.target.result})`;
          preview.classList.add('has-image');
          const sp = preview.querySelector('span');
          if (sp) sp.style.display = 'none';
          if (urlField) urlField.value = '';
        };
        reader.readAsDataURL(f);
      });
    });
  }
  initUploaders();

  /* ===== DRAG & DROP REORDER (generic, per-row) ===== */
  // dragState shared across rows in the same tbody; one var is fine since only one drag happens at a time
  let _dragRow = null;

  function attachDragRow(row, tbody, endpoint, csrf, ctxRaw) {
    if (row.dataset.dragWired) return;
    row.dataset.dragWired = '1';
    row.draggable = true;

    row.addEventListener('dragstart', (e) => {
      _dragRow = row;
      row.classList.add('dragging');
      e.dataTransfer.effectAllowed = 'move';
      try { e.dataTransfer.setData('text/plain', row.dataset.id); } catch {}
    });
    row.addEventListener('dragend', () => {
      row.classList.remove('dragging');
      tbody.querySelectorAll('.drop-above, .drop-below').forEach((r) => r.classList.remove('drop-above', 'drop-below'));
      _dragRow = null;
    });
    row.addEventListener('dragover', (e) => {
      e.preventDefault();
      if (!_dragRow || _dragRow === row) return;
      e.dataTransfer.dropEffect = 'move';
      const rect = row.getBoundingClientRect();
      const isAbove = (e.clientY - rect.top) < rect.height / 2;
      tbody.querySelectorAll('.drop-above, .drop-below').forEach((r) => r.classList.remove('drop-above', 'drop-below'));
      row.classList.add(isAbove ? 'drop-above' : 'drop-below');
    });
    row.addEventListener('drop', (e) => {
      e.preventDefault();
      if (!_dragRow || _dragRow === row) return;
      const rect = row.getBoundingClientRect();
      const isAbove = (e.clientY - rect.top) < rect.height / 2;
      if (isAbove) tbody.insertBefore(_dragRow, row);
      else tbody.insertBefore(_dragRow, row.nextSibling);

      const order = Array.from(tbody.querySelectorAll('tr.drag-row')).map((r) => parseInt(r.dataset.id, 10));

      const fd = new FormData();
      fd.append('csrf', csrf);
      ctxRaw.split('&').filter(Boolean).forEach((pair) => {
        const eq = pair.indexOf('=');
        if (eq < 0) return;
        fd.append(pair.slice(0, eq), pair.slice(eq + 1));
      });
      order.forEach((id, i) => fd.append(`order[${i}]`, id));

      fetch(endpoint, { method: 'POST', body: fd, credentials: 'same-origin' })
        .then((r) => r.json())
        .then((data) => {
          if (data && data.ok) {
            toast('Order saved');
            order.forEach((id, i) => {
              const inp = tbody.querySelector(`tr[data-id="${id}"] input[name=sort_order]`);
              if (inp) inp.value = (i + 1) * 10;
            });
          } else {
            toast((data && data.error) || 'Save failed', true);
          }
        })
        .catch(() => toast('Network error', true));
    });
  }

  function initReorder(scope) {
    (scope || document).querySelectorAll('[data-reorder]').forEach((table) => {
      const endpoint = table.dataset.reorder;
      const csrf = table.dataset.csrf;
      const ctxRaw = table.dataset.context || '';
      const tbody = table.querySelector('tbody');
      if (!tbody) return;
      tbody.querySelectorAll('tr.drag-row').forEach((row) => {
        attachDragRow(row, tbody, endpoint, csrf, ctxRaw);
      });
    });
  }
  initReorder();

  // Re-attach drag on a single replaced row
  function rewireRowAfterReplace(newRow) {
    const table = newRow.closest('table[data-reorder]');
    if (!table) return;
    const tbody = table.querySelector('tbody');
    attachDragRow(newRow, tbody, table.dataset.reorder, table.dataset.csrf, table.dataset.context || '');
  }

  /* ===== DRAG & DROP REORDER (whole sections, e.g. modifier groups) =====
     A section is a big block containing its own inputs, so ONLY its handle
     initiates the drag — unlike rows, the whole block is not draggable. */
  let _dragSection = null;

  function attachDragSection(section, container, endpoint, csrf) {
    if (section.dataset.dragWired) return;
    section.dataset.dragWired = '1';
    const handle = section.querySelector('.drag-handle');
    if (!handle) return;
    handle.draggable = true;

    handle.addEventListener('dragstart', (e) => {
      _dragSection = section;
      section.classList.add('dragging');
      e.dataTransfer.effectAllowed = 'move';
      try { e.dataTransfer.setData('text/plain', section.dataset.sectionId); } catch {}
    });
    handle.addEventListener('dragend', () => {
      section.classList.remove('dragging');
      container.querySelectorAll('.drop-above, .drop-below').forEach((s) => s.classList.remove('drop-above', 'drop-below'));
      _dragSection = null;
    });
    section.addEventListener('dragover', (e) => {
      if (!_dragSection || _dragSection === section) return;
      e.preventDefault();
      e.dataTransfer.dropEffect = 'move';
      const rect = section.getBoundingClientRect();
      const isAbove = (e.clientY - rect.top) < rect.height / 2;
      container.querySelectorAll('.drop-above, .drop-below').forEach((s) => s.classList.remove('drop-above', 'drop-below'));
      section.classList.add(isAbove ? 'drop-above' : 'drop-below');
    });
    section.addEventListener('drop', (e) => {
      if (!_dragSection || _dragSection === section) return;
      e.preventDefault();
      const rect = section.getBoundingClientRect();
      const isAbove = (e.clientY - rect.top) < rect.height / 2;
      if (isAbove) container.insertBefore(_dragSection, section);
      else container.insertBefore(_dragSection, section.nextSibling);

      const order = Array.from(container.querySelectorAll('[data-section-id]')).map((s) => parseInt(s.dataset.sectionId, 10));

      const fd = new FormData();
      fd.append('csrf', csrf);
      order.forEach((id, i) => fd.append(`order[${i}]`, id));

      fetch(endpoint, { method: 'POST', body: fd, credentials: 'same-origin' })
        .then((r) => r.json())
        .then((data) => {
          if (data && data.ok) toast('Order saved');
          else toast((data && data.error) || 'Save failed', true);
        })
        .catch(() => toast('Network error', true));
    });
  }

  function initSectionReorder(scope) {
    (scope || document).querySelectorAll('[data-reorder-sections]').forEach((container) => {
      const endpoint = container.dataset.reorderSections;
      const csrf = container.dataset.csrf;
      Array.from(container.children).filter((c) => c.hasAttribute('data-section-id')).forEach((section) => {
        attachDragSection(section, container, endpoint, csrf);
      });
    });
  }
  initSectionReorder();

  /* ===== MODAL (right slide-in) =============================
     The modal's close button (X) is the ONLY way to close it.
     ESC and backdrop clicks are intentionally ignored.
  ============================================================ */
  let modalEl, modalBody, modalTitle, modalEyebrow, modalClose;
  let lastFocus = null;
  let isLoading = false;

  function ensureModal() {
    modalEl = document.getElementById('app-modal');
    if (!modalEl) return false;
    modalBody = modalEl.querySelector('.modal__body');
    modalTitle = modalEl.querySelector('.modal__title');
    modalEyebrow = modalEl.querySelector('.modal__eyebrow');
    modalClose = modalEl.querySelector('.modal__close');
    return true;
  }

  function openModal(url, opts) {
    if (!ensureModal()) return;
    opts = opts || {};
    lastFocus = document.activeElement;
    modalEl.hidden = false;
    document.body.classList.add('modal-open');

    if (modalEyebrow) modalEyebrow.textContent = opts.eyebrow || '';
    if (modalTitle) modalTitle.textContent = opts.title || 'Loading';

    modalBody.innerHTML = '<div class="modal__loader"><div class="modal__loader__spin"></div>Loading…</div>';
    isLoading = true;

    const u = new URL(url, location.href);
    u.searchParams.set('modal', '1');

    fetch(u.toString(), {
      credentials: 'same-origin',
      headers: { 'X-Requested-With': 'XMLHttpRequest' }
    })
      .then((r) => r.text())
      .then((html) => {
        modalBody.innerHTML = html;
        isLoading = false;

        // Pull the title from the loaded fragment if it has one
        const frag = modalBody.querySelector('[data-modal-title]');
        if (frag && modalTitle) modalTitle.textContent = frag.dataset.modalTitle;
        const eye = modalBody.querySelector('[data-modal-eyebrow]');
        if (eye && modalEyebrow) modalEyebrow.textContent = eye.dataset.modalEyebrow;

        // Wire interactive bits inside modal
        wireRowControls(modalBody);
        wireConfirms(modalBody);
        initUploaders(modalBody);

        // Wire form
        const form = modalBody.querySelector('form');
        if (form) wireModalForm(form);

        // Focus first input
        const first = modalBody.querySelector('input:not([type=hidden]), select, textarea, button');
        if (first) first.focus();
      })
      .catch(() => {
        modalBody.innerHTML = '<div class="modal__loader" style="color:var(--bad)">Failed to load. Close and try again.</div>';
        isLoading = false;
      });
  }

  function closeModal() {
    if (!modalEl || modalEl.hidden) return;
    if (isLoading) return;
    modalEl.hidden = true;
    modalBody.innerHTML = '';
    document.body.classList.remove('modal-open');
    if (lastFocus && lastFocus.focus) {
      try { lastFocus.focus(); } catch {}
    }
  }

  function wireModalForm(form) {
    form.addEventListener('submit', (e) => {
      e.preventDefault();

      const fd = new FormData(form);
      fd.set('modal', '1');

      // Pass drag_mode hint so server renders the new row with the drag handle column
      // when the original row was a drag-row.
      const editingIdField = form.querySelector('input[name=id]');
      const editingId = editingIdField ? parseInt(editingIdField.value || '0', 10) : 0;
      if (editingId) {
        const origRow = document.querySelector(`tr[data-id="${editingId}"]`);
        if (origRow && origRow.classList.contains('drag-row')) {
          fd.set('drag_mode', '1');
        }
      }

      const submitBtn = form.querySelector('button[type=submit]');
      const oldText = submitBtn ? submitBtn.textContent : '';
      if (submitBtn) { submitBtn.disabled = true; submitBtn.textContent = 'Saving…'; }
      if (modalClose) modalClose.disabled = true;

      const action = form.getAttribute('action') || form.dataset.action || location.href;

      fetch(action, {
        method: 'POST',
        body: fd,
        credentials: 'same-origin',
        headers: { 'X-Requested-With': 'XMLHttpRequest', 'Accept': 'application/json' }
      })
        .then((r) => r.json().then((j) => ({ status: r.status, body: j })))
        .then(({ status, body }) => {
          const data = body || {};
          if (data.ok) {
            // Update in place when editing an existing row
            if (data.mode === 'updated' && data.id && data.row_html) {
              const tr = document.querySelector(`tr[data-id="${data.id}"]`);
              if (tr) {
                const tmp = document.createElement('tbody');
                tmp.innerHTML = data.row_html.trim();
                const newTr = tmp.firstElementChild;
                if (newTr) {
                  tr.replaceWith(newTr);
                  newTr.style.background = 'rgba(8, 145, 178, 0.12)';
                  setTimeout(() => { newTr.style.transition = 'background .8s'; newTr.style.background = ''; }, 50);
                  wireRowControls(newTr);
                  rewireRowAfterReplace(newTr);
                }
              }
              toast(data.message || 'Saved');
              closeModalForce();
              return;
            }
            // For brand new items, sort position depends on category — reload to land in the right spot
            toast(data.message || 'Saved');
            sessionStorage.setItem('admin-scroll', String(window.scrollY));
            setTimeout(() => location.reload(), 320);
          } else {
            toast((data && data.err) || 'Save failed', true);
            if (submitBtn) { submitBtn.disabled = false; submitBtn.textContent = oldText; }
            if (modalClose) modalClose.disabled = false;
          }
        })
        .catch(() => {
          toast('Network error', true);
          if (submitBtn) { submitBtn.disabled = false; submitBtn.textContent = oldText; }
          if (modalClose) modalClose.disabled = false;
        });
    });
  }

  // Restore scroll after a save-triggered reload
  (function restoreScroll() {
    const sy = sessionStorage.getItem('admin-scroll');
    if (sy !== null) {
      sessionStorage.removeItem('admin-scroll');
      const y = parseInt(sy, 10);
      if (!isNaN(y)) {
        // wait a tick for layout to settle
        requestAnimationFrame(() => window.scrollTo(0, y));
      }
    }
  })();

  function closeModalForce() {
    if (modalClose) modalClose.disabled = false;
    isLoading = false;
    closeModal();
  }

  // Open via [data-modal-open]
  document.addEventListener('click', (e) => {
    const opener = e.target.closest('[data-modal-open]');
    if (opener) {
      e.preventDefault();
      const href = opener.getAttribute('href') || opener.dataset.modalUrl;
      if (!href) return;
      openModal(href, {
        eyebrow: opener.dataset.modalEyebrow || '',
        title: opener.dataset.modalTitle || ''
      });
      return;
    }
    // Close button is the ONLY thing that closes the modal
    if (e.target.closest('.modal__close')) {
      e.preventDefault();
      closeModal();
    }
    // NOTE: deliberately no backdrop click handler.
  });

  // Block ESC from closing the modal
  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && document.body.classList.contains('modal-open')) {
      e.preventDefault();
      e.stopPropagation();
    }
  }, true);

  // Block form submit Enter key from accidentally closing on data-confirm chain — already handled above.

  // Expose for external triggers if needed
  window.GQ = window.GQ || {};
  window.GQ.openModal = openModal;
  window.GQ.closeModal = closeModal;
  window.GQ.toast = toast;
})();
