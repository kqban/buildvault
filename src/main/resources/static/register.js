(async () => {
    const form = document.getElementById('register-form');
    const button = document.getElementById('register-button');
    const message = document.getElementById('message');
    let csrf;
    const showError = text => { message.textContent = text; message.hidden = false; };
    try {
        const response = await fetch('/api/csrf');
        if (!response.ok) throw new Error();
        csrf = await response.json();
        button.disabled = false;
    } catch {
        showError('Не удалось подключиться к серверу. Обновите страницу.');
    }
    form.addEventListener('submit', async event => {
        event.preventDefault();
        const input = Object.fromEntries(new FormData(form));
        if (input.password !== input.passwordConfirmation) {
            showError('Пароли не совпадают');
            form.elements.passwordConfirmation.focus();
            return;
        }
        button.disabled = true;
        button.textContent = 'Создание аккаунта…';
        form.setAttribute('aria-busy', 'true');
        message.hidden = true;
        try {
            const response = await fetch('/api/auth/register', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token },
                body: JSON.stringify(input)
            });
            const result = await response.json();
            if (!response.ok) throw new Error(result.message || (response.status === 403 ? 'Сессия истекла. Обновите страницу.' : 'Не удалось создать аккаунт'));
            location.href = '/login.html?registered=1&username=' + encodeURIComponent(result.username);
        } catch (error) {
            showError(error.message || 'Не удалось создать аккаунт');
        } finally {
            button.disabled = false;
            button.textContent = 'Создать аккаунт';
            form.removeAttribute('aria-busy');
        }
    });
})();
