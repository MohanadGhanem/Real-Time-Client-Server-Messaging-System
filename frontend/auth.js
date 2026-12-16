(() => {
  'use strict';
  const $ = id => document.getElementById(id);
  let mode = 'login';
  let submitting = false;
  function setMode(next) {
    mode = next;
    $('loginTab').classList.toggle('active', mode === 'login');
    $('registerTab').classList.toggle('active', mode === 'register');
    $('loginTab').setAttribute('aria-pressed', String(mode === 'login'));
    $('registerTab').setAttribute('aria-pressed', String(mode === 'register'));
    $('displayNameField').hidden = mode !== 'register';
    $('displayName').required = mode === 'register';
    $('confirmPasswordField').hidden = mode !== 'register';
    $('confirmPassword').required = mode === 'register';
    $('password').autocomplete = mode === 'register' ? 'new-password' : 'current-password';
    $('formHeading').textContent = mode === 'login' ? 'Log in' : 'Create an account';
    $('formSubhead').textContent = mode === 'login' ? 'Sign in to continue your conversations.' : 'Register to start your conversations.';
    $('submitAccount').textContent = mode === 'login' ? 'Log in' : 'Create account';
    $('accountError').textContent = '';
  }
  $('loginTab').addEventListener('click', () => setMode('login'));
  $('registerTab').addEventListener('click', () => setMode('register'));
  $('accountForm').addEventListener('submit', async e => {
    e.preventDefault();
    if (submitting) return;
    submitting = true;
    $('submitAccount').disabled = true;
    $('accountError').textContent = '';
    const payload = {username: $('username').value.trim(), password: $('password').value};
    if (mode === 'register') {
      payload.displayName = $('displayName').value.trim();
      if (payload.password !== $('confirmPassword').value) {
        $('accountError').textContent = 'Passwords do not match.';
        submitting = false;
        $('submitAccount').disabled = false;
        return;
      }
    }
    try {
      const endpoint = mode === 'register' ? '/api/auth/register' : '/api/auth/login';
      const response = await fetch(endpoint, {method:'POST',headers:{'Content-Type':'application/json'},credentials:'same-origin',body:JSON.stringify(payload)});
      const result = await response.json().catch(() => ({}));
      if (!response.ok) throw new Error(result.error || `Request failed (${response.status})`);
      if (mode === 'register') {
        const login = await fetch('/api/auth/login', {method:'POST',headers:{'Content-Type':'application/json'},credentials:'same-origin',body:JSON.stringify({username:payload.username,password:payload.password})});
        const body = await login.json().catch(() => ({}));
        if (!login.ok) throw new Error(body.error || 'Account created. Sign in to continue.');
      }
      location.replace('/protocol.html');
    } catch (error) {
      $('accountError').textContent = error.message || 'Could not connect to the server';
    } finally {
      submitting = false;
      $('submitAccount').disabled = false;
    }
  });
  fetch('/api/auth/me',{credentials:'same-origin',cache:'no-store'})
    .then(r => { if (r.ok) location.replace('/protocol.html'); })
    .catch(() => { $('accountError').textContent = 'Cannot reach the Java server. Is it running?'; });
})();
