let editingUser;

async function loadUsers(){
    const query=$('user-query').value.trim();
    const data=await api('/api/users?'+new URLSearchParams({q:query}));
    $('user-count').textContent=quantity(data.length,'пользователь','пользователя','пользователей');
    $('users-reset').hidden=!query;
    $('users').replaceChildren();
    $('empty-users').hidden=!!data.length;
    for(const user of data){
        const row=el('tr');
        const name=el('td',user.username,'user-name');
        const title=el('td',user.jobTitle||'Не указана','user-job-title'+(user.jobTitle?'':' muted'));
        const access=el('td');access.append(el('span',user.role==='ADMIN'?'Администратор сайта':'Пользователь сайта','badge'));
        const action=el('td');
        const edit=el('button','Изменить','ghost small');
        edit.type='button';edit.setAttribute('aria-label','Изменить должность '+user.username);
        edit.onclick=()=>{
            editingUser=user;
            $('job-title-user').textContent=user.username;
            $('job-title-form').elements.jobTitle.value=user.jobTitle;
            $('job-title-error').hidden=true;
            $('job-title-dialog').showModal();
        };
        action.append(edit);row.append(name,title,access,el('td',date(user.createdAt)),action);$('users').append(row);
    }
}

function configureUsers(){
    $('user-query').value=new URLSearchParams(location.search).get('q')||'';
    const dialog=$('job-title-dialog'),save=$('job-title-save'),cancel=$('job-title-cancel');
    cancel.onclick=()=>dialog.close();
    dialog.addEventListener('cancel',event=>{if(save.disabled)event.preventDefault();});
    $('job-title-form').onsubmit=async event=>{
        event.preventDefault();if(!editingUser)return;
        save.disabled=true;cancel.disabled=true;save.textContent='Сохранение…';$('job-title-error').hidden=true;
        try{
            await api(`/api/users/${editingUser.id}/job-title`,{
                method:'PATCH',headers:{'Content-Type':'application/json'},
                body:JSON.stringify({jobTitle:$('job-title-form').elements.jobTitle.value})
            });
            dialog.close();await loadUsers();tell('Должность сохранена',true);
        }catch(error){
            if(dialog.open){$('job-title-error').textContent=error.message;$('job-title-error').hidden=false;}
            else tell('Должность сохранена, но список не обновился. Обновите страницу.');
        }finally{save.disabled=false;cancel.disabled=false;save.textContent='Сохранить';}
    };
}

