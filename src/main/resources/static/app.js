"use strict";
const $=id=>document.getElementById(id); const labels={DRAFT:'Черновик',TESTING:'Тестирование',READY:'Готова',FAILED:'Ошибка',DISTRIBUTION:'Дистрибутив',SYMBOLS:'Символы отладки',REPORT:'Отчёт',OTHER:'Другое'};
let csrf,me,currentBuild,currentTeams=[]; const id=Number(new URLSearchParams(location.search).get('id'));
function tell(message,success=false){$('message').textContent=message;$('message').className=success?'success':'';$('message').hidden=false;}
async function api(url,options={}){options.headers={...options.headers};if(options.method&&options.method!=='GET')options.headers[csrf.headerName]=csrf.token;const r=await fetch(url,options);if(r.status===401){location.href='login.html';throw Error('Сеанс завершён');}if(!r.ok){let x;try{x=await r.json()}catch{}throw Error(x?.message||(r.status===403?'Недостаточно прав или истёк защитный токен. Обновите страницу.':'Запрос не выполнен: '+r.status));}return r.status===204?null:r.json();}
function el(tag,text,cls){const e=document.createElement(tag);if(text!==undefined)e.textContent=text;if(cls)e.className=cls;return e;}
function quantity(n,one,few,many){const a=n%10,b=n%100;return n+' '+(a===1&&b!==11?one:a>=2&&a<=4&&(b<12||b>14)?few:many)}
function badge(status){return el('span',labels[status]||status,'badge '+status)}
function metric(value,label){const d=el('div',undefined,'metric');d.append(el('small',label),el('strong',String(value)));return d;}
function date(value){return new Date(value).toLocaleString('ru-RU',{dateStyle:'short',timeStyle:'short'})}
function size(value){return value<1024?value+' Б':value<1048576?(value/1024).toFixed(1)+' КБ':(value/1048576).toFixed(1)+' МБ'}
function autocomplete(input,list,onChoose){
    let active=-1,items=[];
    const close=()=>{list.hidden=true;input.setAttribute('aria-expanded','false');input.removeAttribute('aria-activedescendant');active=-1;};
    const highlight=index=>{active=index;[...list.children].forEach((option,i)=>option.setAttribute('aria-selected',String(i===active)));if(active>=0){input.setAttribute('aria-activedescendant',list.children[active].id);list.children[active].scrollIntoView({block:'nearest'});}else input.removeAttribute('aria-activedescendant');};
    const render=(values,emptyMessage='Ничего не найдено')=>{
        items=values.slice(0,8);list.replaceChildren();active=-1;
        if(!input.value.trim()){close();return;}
        if(!items.length){list.append(el('div',emptyMessage,'autocomplete-empty'));}
        for(const [index,item] of items.entries()){
            const option=el('button',item.label,'autocomplete-option');option.type='button';option.id=list.id+'-'+index;option.setAttribute('role','option');option.setAttribute('aria-selected','false');
            option.addEventListener('pointerdown',event=>event.preventDefault());
            option.addEventListener('click',()=>{close();onChoose(item);});list.append(option);
        }
        list.hidden=false;input.setAttribute('aria-expanded','true');
    };
    input.addEventListener('keydown',event=>{
        if(event.key==='Escape'){close();return;}
        if(list.hidden||!items.length)return;
        if(event.key==='ArrowDown'||event.key==='ArrowUp'){event.preventDefault();highlight((active+(event.key==='ArrowDown'?1:items.length-1))%items.length);}
        if(event.key==='Enter'&&active>=0){event.preventDefault();const chosen=items[active];close();onChoose(chosen);}
    });
    input.addEventListener('blur',()=>setTimeout(close,120));
    return {render,close};
}
function configureProjectSearch(){
    const input=$('nav-project-query'),form=input.form;
    const list=el('div',undefined,'autocomplete-options');list.id='nav-project-options';list.setAttribute('role','listbox');list.hidden=true;form.append(list);
    input.setAttribute('role','combobox');input.setAttribute('aria-autocomplete','list');input.setAttribute('aria-controls',list.id);input.setAttribute('aria-expanded','false');
    const menu=autocomplete(input,list,item=>{location.href='project.html?id='+item.id});
    let timer,request=0;
    input.addEventListener('input',()=>{
        clearTimeout(timer);const query=input.value.trim(),current=++request;
        if(!query){menu.close();return;}
        timer=setTimeout(async()=>{
            try{const projects=await api('/api/projects?'+new URLSearchParams({q:query}));if(current!==request)return;menu.render(projects.filter(p=>p.name.toLocaleLowerCase('ru').includes(query.toLocaleLowerCase('ru'))).map(p=>({id:p.id,label:p.name+" · "+p.teamName})), 'Проекты не найдены');}
            catch(error){if(current===request)menu.render([],error.message);}
        },140);
    });
    form.addEventListener('submit',()=>menu.close());
}
function configureMemberSearch(){
    const input=$('member-user'),list=$('member-user-options'),hint=$('member-search-hint');
    const menu=autocomplete(input,list,item=>{input.value=item.label;hint.textContent='Выбран пользователь: '+item.label;input.focus();});
    let available=[];
    const update=()=>{
        const query=input.value.trim().toLocaleLowerCase('ru');
        if(!query){menu.close();hint.textContent=available.length?'Введите логин или выберите пользователя из подсказок.':'Все зарегистрированные пользователи уже в команде.';return;}
        const matches=available.filter(u=>u.username.toLocaleLowerCase('ru').includes(query));
        menu.render(matches.map(u=>({label:u.username})), 'Пользователь не найден');
        hint.textContent=matches.length?`${quantity(matches.length,'вариант','варианта','вариантов')} по запросу`:'Пользователь не найден';
    };
    input.addEventListener('input',update);
    input.addEventListener('focus',update);
    return {setUsers(users){available=users;input.value='';menu.close();update();},isAvailable(username){return available.some(u=>u.username.toLocaleLowerCase('ru')===username.trim().toLocaleLowerCase('ru'));}};
}
let memberSearch;
const eventLabels={TEAM_CREATED:'Создана команда',MEMBER_ADDED:'Добавлен участник',MEMBER_REMOVED:'Участник удалён',MEMBER_TITLE_CHANGED:'Изменена должность',PROJECT_CREATED:'Создан проект',BUILD_CREATED:'Создана сборка',STATUS_CHANGED:'Изменён статус',BUILD_PUBLISHED:'Версия опубликована',BUILD_UNPUBLISHED:'Публикация снята',ARTIFACT_UPLOADED:'Загружен файл',ARTIFACT_DELETED:'Удалён файл'};
async function showTeamEvents(team){
    const events=await api(`/api/teams/${team.id}/events`),list=$('team-events');
    list.replaceChildren();
    if(!events.length){list.append(el('div','Действий пока нет.','empty'));return;}
    for(const event of events){
        const row=el('div',undefined,'event-row');
        const subject=event.action==='STATUS_CHANGED'?event.subject.replace(/ → (DRAFT|TESTING|READY|FAILED)$/,(_,status)=>' → '+labels[status]):event.subject;
        row.append(el('strong',(eventLabels[event.action]||event.action)+' · '+subject),el('small',event.actor+' · '+date(event.createdAt)));
        list.append(row);
    }
}
let removingMember;
function configureMemberRemoval(){
    const dialog=$('remove-member-dialog'),confirm=$('remove-member-confirm'),cancel=$('remove-member-cancel');
    cancel.onclick=()=>dialog.close();
    dialog.addEventListener('cancel',event=>{if(confirm.disabled)event.preventDefault()});
    confirm.onclick=async()=>{
        if(!removingMember)return;
        confirm.disabled=true;cancel.disabled=true;$('remove-member-error').hidden=true;
        try{
            await api(`/api/teams/${removingMember.team.id}/members/${removingMember.member.id}`,{method:'DELETE'});
            const team=removingMember.team;removingMember=null;dialog.close();await openTeam(team);tell('Участник удалён из команды',true);
        }catch(error){$('remove-member-error').textContent=error.message;$('remove-member-error').hidden=false}
        finally{confirm.disabled=false;cancel.disabled=false}
    };
}
function openMemberRemoval(team,member){
    removingMember={team,member};
    $('remove-member-description').textContent=`Пользователь «${member.username}» сразу потеряет доступ к закрытым проектам, сборкам и файлам этой команды. Его аккаунт останется на сайте.`;
    $('remove-member-error').hidden=true;
    $('remove-member-dialog').showModal();
}
async function loadTeamOptions(){currentTeams=await api('/api/teams');const select=$('project-team');if(select){select.replaceChildren();for(const t of currentTeams.filter(t=>t.isOwner)){const o=el('option',t.name);o.value=t.id;select.append(o)}$('toggle-create').hidden=select.options.length===0;}}
async function showTeams(){currentTeams=await api('/api/teams');$('team-list').replaceChildren();if(!currentTeams.length)$('team-list').append(el('div','Создайте первую команду.','empty'));for(const t of currentTeams){const button=el('button',t.name,'secondary');button.onclick=()=>openTeam(t);$('team-list').append(button)}}
async function openTeam(team){
    $('team-detail').hidden=false;
    $('team-name').textContent=team.name;
    $('team-role').textContent=team.isOwner?'Ваша роль: администратор команды':'Ваша роль: участник команды';
    const members=await api(`/api/teams/${team.id}/members`);
    $('team-members').replaceChildren();
    for(const m of members){
        const row=el('div',undefined,'member-row');
        const identity=el('div',undefined,'member-identity');
        const heading=el('div',undefined,'member-identity-heading');
        heading.append(el('strong',m.username),el('span',m.isOwner?'Администратор команды':'Участник','badge member-role'));
        identity.append(heading,el('small','Должность в команде: '+(m.jobTitle||'не назначена')));
        row.append(identity);
        if(team.isOwner){
            const actions=el('div',undefined,'member-actions');
            const edit=el('button','Изменить должность','secondary small');
            edit.setAttribute('aria-label','Изменить должность '+m.username);
            edit.onclick=async()=>{
                const title=prompt('Должность участника',m.jobTitle);
                if(title===null)return;
                try{await api(`/api/teams/${team.id}/members/${m.id}/job-title`,{method:'PATCH',headers:{'Content-Type':'application/json'},body:JSON.stringify({jobTitle:title})});await openTeam(team)}catch(e){tell(e.message)}
            };
            actions.append(edit);
            if(!m.isOwner){const remove=el('button','Убрать','ghost small');remove.type='button';remove.setAttribute('aria-label','Убрать из команды '+m.username);remove.onclick=()=>openMemberRemoval(team,m);actions.append(remove)}
            row.append(actions);
        }
        $('team-members').append(row);
    }
    const form=$('member-form');form.hidden=!team.isOwner;
    if(team.isOwner){
        const users=await api(`/api/teams/${team.id}/available-users`);
        const available=users.filter(u=>!members.some(m=>m.id===u.id));
        memberSearch.setUsers(available);
        form.querySelector('button').disabled=!available.length;
        form.onsubmit=async e=>{
            e.preventDefault();const username=$('member-user').value.trim();
            if(!memberSearch.isAvailable(username)){tell('Выберите зарегистрированного пользователя из подсказок.');$('member-user').focus();return;}
            try{await api(`/api/teams/${team.id}/members`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({username,jobTitle:form.elements.jobTitle.value})});form.reset();await openTeam(team);tell('Участник добавлен',true)}catch(err){tell(err.message)}
        };
    }
    await showTeamEvents(team);
}
async function showFeed(){const items=await api('/api/feed');$('feed-list').replaceChildren();if(!items.length)$('feed-list').append(el('div','Опубликованных версий пока нет.','empty'));for(const b of items){const a=el('a',undefined,'project-card');a.href=`build.html?id=${b.id}`;a.append(el('span',b.teamName,'card-overline'),el('h2',b.projectName),el('p',`${b.version} · ${b.platform} · ${b.channel}`),el('span','Открыть версию','card-action'));$('feed-list').append(a)}}
async function projects(){const query=(new URLSearchParams(location.search).get('q')||'').trim();const data=await api('/api/projects?'+new URLSearchParams({q:query}));$('nav-project-query').value=query;$('project-search-summary').hidden=!query;$('project-search-text').textContent=query?'Поиск: «'+query+'»':'';$('projects').replaceChildren();$('count').textContent=quantity(data.length,'проект','проекта','проектов');if(!data.length)$('projects').append(el('div',query?'Проекты по этому запросу не найдены.':'Пока нет проектов. Создайте первый игровой проект.','empty'));for(const p of data){const a=el('a',undefined,'project-card');a.href='project.html?id='+p.id;a.append(el('span',p.teamName,'card-overline'),el('h2',p.name),el('p',p.description||'Описание не добавлено'),el('span','Сборки и артефакты','card-action'));$('projects').append(a);}}
async function builds(){const query=new URLSearchParams(new FormData($('filter-form')));const data=await api(`/api/projects/${id}/builds?${query}`);$('builds').replaceChildren();$('empty-builds').hidden=!!data.length;$('count').textContent=data.length+' найдено';for(const b of data){const row=el('tr');for(const t of [b.version,b.platform,b.channel])row.append(el('td',t));const s=el('td');s.append(badge(b.status));row.append(s,el('td',date(b.createdAt)));const cell=el('td');const a=el('a','Открыть','download');a.href='build.html?id='+b.id;cell.append(a);row.append(cell);$('builds').append(row);}}
async function project(){const p=await api('/api/projects/'+id);const rights=await api('/api/projects/'+id+'/access');document.querySelectorAll('[data-team-admin]').forEach(x=>x.hidden=!rights.canManage);$('title').textContent=p.name;$('team-context').textContent='Команда: '+p.teamName;$('description').textContent=p.description;const all=await api(`/api/projects/${id}/builds`);$('metrics').replaceChildren(metric(all.length,'Всего сборок'),metric(all.filter(x=>x.status==='READY').length,'Готовы к использованию'),metric(new Set(all.map(x=>x.platform)).size,'Платформ'));await builds();}
async function build(){const b=await api('/api/builds/'+id);currentBuild=b;const p={name:b.projectName};$('back').href=b.isMember?'project.html?id='+b.projectId:'feed.html';$('back').textContent=b.isMember?'Сборки проекта':'Общая лента';document.querySelectorAll('[data-team-admin]').forEach(x=>x.hidden=!b.canManage);$('visibility-label').textContent=b.isPublic?'Общедоступная версия':'Только для команды';$('visibility-toggle').textContent=b.isPublic?'Снять с публикации':'Опубликовать';$('visibility-toggle').onclick=async()=>{try{await api(`/api/builds/${id}/visibility`,{method:'PATCH',headers:{'Content-Type':'application/json'},body:JSON.stringify({isPublic:!b.isPublic})});await build();tell('Видимость версии изменена',true)}catch(e){tell(e.message)}};$('title').textContent='Версия '+b.version;$('description').textContent=p.name+' / '+b.platform+' / '+b.channel;$('status').replaceChildren(badge(b.status));$('notes').textContent=b.notes||'Примечания отсутствуют';$('commit').textContent=b.commitHash||'Не указан';$('status-form').elements.status.value=b.status;await artifacts();}
async function artifacts(){const data=await api(`/api/builds/${id}/artifacts`);$('count').textContent=quantity(data.length,'файл','файла','файлов');$('metrics').replaceChildren(metric(data.length,'Артефактов'),metric(size(data.reduce((a,b)=>a+b.sizeBytes,0)),'Общий размер'),metric(currentBuild.channel,'Канал распространения'));$('artifacts').replaceChildren();if(!data.length)$('artifacts').append(el('div','В этой сборке пока нет файлов.','empty'));for(const a of data){const d=el('div',undefined,'artifact'),top=el('div',undefined,'artifact-top'),link=el('a','Скачать','download');link.href=`/api/artifacts/${a.id}/download`;const actions=el('div',undefined,'artifact-actions');actions.append(link);if(currentBuild.canManage){const remove=el('button','Удалить','ghost artifact-delete');remove.type='button';remove.setAttribute('aria-label','Удалить '+a.name);remove.onclick=()=>openArtifactDeletion(a);actions.append(remove);}top.append(el('h3',a.name),actions);d.append(top,el('p',`${labels[a.type]} · ${size(a.sizeBytes)} · ${date(a.createdAt)}`),el('code','SHA-256: '+a.sha256));$('artifacts').append(d);}}
let deletingArtifact;
function openArtifactDeletion(artifact){
    deletingArtifact=artifact;
    $('delete-artifact-description').textContent=`Файл «${artifact.name}» и его запись будут удалены без возможности восстановления. Сама сборка останется.`;
    $('delete-artifact-error').hidden=true;
    $('delete-artifact-dialog').showModal();
}
function configureArtifactDeletion(){
    const dialog=$('delete-artifact-dialog'),confirm=$('delete-artifact-confirm'),cancel=$('delete-artifact-cancel');
    cancel.onclick=()=>dialog.close();
    dialog.addEventListener('cancel',event=>{if(confirm.disabled)event.preventDefault();});
    confirm.onclick=async()=>{
        if(!deletingArtifact)return;
        confirm.disabled=true;cancel.disabled=true;confirm.textContent='Удаление…';$('delete-artifact-error').hidden=true;
        try{
            await api(`/api/artifacts/${deletingArtifact.id}`,{method:'DELETE'});
            dialog.close();deletingArtifact=null;await artifacts();tell('Файл удалён',true);
            $('artifact-form').querySelector('button').focus();
        }catch(error){if(dialog.open){$('delete-artifact-error').textContent=error.message;$('delete-artifact-error').hidden=false;}else{tell('Файл удалён, но список не обновился. Обновите страницу.');}}
        finally{confirm.disabled=false;cancel.disabled=false;confirm.textContent='Удалить файл';}
    };
}
function bind(formId,url,refresh,multipart=false,method='POST'){const form=$(formId);if(!form)return;form.addEventListener('submit',async e=>{e.preventDefault();const button=form.querySelector('button');const original=button.textContent;button.disabled=true;button.textContent=multipart?'Загрузка…':'Сохранение…';form.setAttribute('aria-busy','true');try{const data=new FormData(form);const options={method};if(multipart){const f=data.get('file');if(f.size>25*1024*1024)throw Error('Максимальный размер файла — 25 МБ');options.body=data;}else{options.headers={'Content-Type':'application/json'};const values=Object.fromEntries(data);if(values.teamId)values.teamId=Number(values.teamId);options.body=JSON.stringify(values);}await api(url(),options);if(method==='POST'){form.reset();if(form.closest('#create-panel')){form.closest('#create-panel').hidden=true;const toggle=$('toggle-create');toggle.textContent=toggle.dataset.label;toggle.classList.remove('secondary');toggle.setAttribute('aria-expanded','false');}}await refresh();tell('Изменения сохранены',true);}catch(err){tell(err.message)}finally{button.disabled=false;button.textContent=original;form.removeAttribute('aria-busy');}});}
(async()=>{try{csrf=await api('/api/csrf');me=await api('/api/me');$('account').textContent=me.username+' · '+(me.roles.includes('ROLE_ADMIN')?'Администратор сайта':'Пользователь сайта');if(me.roles.includes('ROLE_ADMIN'))document.querySelectorAll('[data-admin]').forEach(x=>x.hidden=false);$('logout').onclick=async()=>{try{const r=await fetch('/logout',{method:'POST',headers:{[csrf.headerName]:csrf.token}});if(!r.ok)throw Error('Не удалось завершить сеанс');location.href='login.html';}catch(e){tell(e.message)}};configureProjectSearch();if($('toggle-create')){const toggle=$('toggle-create');toggle.dataset.label=toggle.textContent;toggle.onclick=()=>{const open=$('create-panel').hidden;$('create-panel').hidden=!open;toggle.setAttribute('aria-expanded',String(open));toggle.textContent=open?'Отмена':toggle.dataset.label;toggle.classList.toggle('secondary',open);if(open)$('create-panel').querySelector('input').focus();};}const page=document.body.dataset.page;const navLink=document.querySelector('nav a[href="'+(page==='about'?'about.html':page==='users'?'users.html':page==='teams'?'teams.html':page==='feed'?'feed.html':'index.html')+'"]');navLink.classList.add('active');navLink.setAttribute('aria-current','page');if(page==='teams'){memberSearch=configureMemberSearch();configureMemberRemoval();await showTeams();bind('team-form',()=>'/api/teams',showTeams);}if(page==='feed'){await showFeed();}if(page==='users'){configureUsers();await loadUsers();}if(page==='projects'){await loadTeamOptions();await projects();bind('project-form',()=>'/api/projects',projects);}if(page==='project'){await project();bind('build-form',()=>`/api/projects/${id}/builds`,project);$('filter-form').onsubmit=e=>{e.preventDefault();builds().catch(e=>tell(e.message));};}if(page==='build'){configureArtifactDeletion();await build();bind('artifact-form',()=>`/api/builds/${id}/artifacts`,artifacts,true);bind('status-form',()=>`/api/builds/${id}/status`,build,false,'PATCH');}}catch(e){tell(e.message)}})();



