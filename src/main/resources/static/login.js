(async () => {
    const message = document.getElementById('message');
    const params = new URLSearchParams(location.search);
    try {
        const response = await fetch('/api/csrf');
        if (!response.ok) throw new Error();
        const csrf = await response.json();
        document.getElementById('csrf').name = csrf.parameterName;
        document.getElementById('csrf').value = csrf.token;
        document.getElementById('login-button').disabled = false;
        if (params.has('error')) {
            message.hidden = false;
            message.textContent = 'Неверное имя пользователя или пароль';
        } else if (params.has('registered')) {
            message.hidden = false;
            message.className = 'success';
            message.textContent = 'Аккаунт создан. Войдите с вашим логином и паролем.';
            document.querySelector('[name="username"]').value = params.get('username') || '';
            document.querySelector('[name="password"]').focus();
        }
    } catch {
        message.hidden = false;
        message.textContent = 'Не удалось подключиться к серверу. Обновите страницу.';
    }
})();
