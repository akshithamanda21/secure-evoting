/* Login and registration page behaviour: show/hide password and the registration step wizard. */
(function () {
    'use strict';

    document.querySelectorAll('[data-toggle-password]').forEach(function (button) {
        const input = document.getElementById(button.dataset.togglePassword);
        button.addEventListener('click', function () {
            const reveal = input.type === 'password';
            input.type = reveal ? 'text' : 'password';
            button.textContent = reveal ? 'Hide' : 'Show';
            button.setAttribute('aria-label', reveal ? 'Hide password' : 'Show password');
        });
    });

    const form = document.getElementById('registerForm');
    if (!form) return;

    const panels = Array.from(form.querySelectorAll('[data-step]'));
    const indicators = Array.from(document.querySelectorAll('[data-step-ind]'));
    const password = document.getElementById('password');
    const confirm = document.getElementById('confirmPassword');
    let current = 0;

    function show(index, focus) {
        current = index;
        panels.forEach(function (panel, i) { panel.hidden = i !== index; });
        indicators.forEach(function (item, i) {
            item.classList.toggle('active', i === index);
            item.classList.toggle('done', i < index);
            if (i === index) item.setAttribute('aria-current', 'step'); else item.removeAttribute('aria-current');
        });
        if (focus) {
            const first = panels[index].querySelector('input:not([type=hidden]), button');
            if (first) first.focus();
        }
    }

    function checkPasswords() {
        confirm.setCustomValidity(confirm.value && confirm.value !== password.value ? 'Passwords do not match.' : '');
    }
    password.addEventListener('input', checkPasswords);
    confirm.addEventListener('input', checkPasswords);

    /** Validates only the fields of the visible step. */
    function stepValid() {
        const fields = panels[current].querySelectorAll('input, textarea, select');
        for (let i = 0; i < fields.length; i++) {
            if (!fields[i].checkValidity()) {
                fields[i].reportValidity();
                return false;
            }
        }
        return true;
    }

    // ---- Aadhaar verification (step 1): the server checks the details against the Aadhaar registry
    const aadhaarStatus = document.getElementById('aadhaarStatus');
    const aadhaarFields = ['nationalId', 'fullName', 'dateOfBirth', 'phone'];
    let verifiedDetails = null;   // the exact details that passed verification
    let verifying = false;

    function aadhaarDetails() {
        return aadhaarFields.map(function (name) { return form.elements[name].value.trim(); }).join('|');
    }

    function setAadhaarStatus(text, state) {
        aadhaarStatus.textContent = text;
        aadhaarStatus.className = 'face-status' + (state ? ' ' + state : '');
    }

    /** Resolves to true when the entered details match the Aadhaar record. */
    function verifyAadhaar() {
        if (verifiedDetails === aadhaarDetails()) return Promise.resolve(true);
        const details = aadhaarDetails();
        const body = new URLSearchParams();
        aadhaarFields.forEach(function (name) { body.append(name, form.elements[name].value.trim()); });
        body.append('_csrf', form.elements['_csrf'].value);
        setAadhaarStatus('Verifying your details with the Aadhaar registry...', 'busy');
        return fetch(form.dataset.aadhaarUrl, { method: 'POST', body: body, credentials: 'same-origin' })
            .then(function (response) {
                if (!response.ok) throw new Error('HTTP ' + response.status);
                return response.json();
            })
            .then(function (result) {
                verifiedDetails = result.verified ? details : null;
                setAadhaarStatus(result.message, result.verified ? 'ok' : 'error');
                return result.verified;
            })
            .catch(function () {
                setAadhaarStatus('Could not reach the Aadhaar verification service. Reload the page and try again.', 'error');
                return false;
            });
    }

    /** Moves on from the visible step; step 1 first has to pass Aadhaar verification. */
    function next() {
        if (verifying || !stepValid()) return;
        if (current !== 0) { show(current + 1, true); return; }
        verifying = true;
        verifyAadhaar().then(function (ok) {
            verifying = false;
            if (ok) show(1, true);
        });
    }

    form.querySelectorAll('[data-next]').forEach(function (button) {
        button.addEventListener('click', next);
    });
    form.querySelectorAll('[data-back]').forEach(function (button) {
        button.addEventListener('click', function () { show(current - 1, true); });
    });

    // Pressing Enter in an earlier step moves forward instead of submitting
    form.addEventListener('submit', function (event) {
        if (current < panels.length - 1) {
            event.preventDefault();
            next();
        }
    });

    show(0, false);
})();
