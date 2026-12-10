const state = {
  user: null,
  branches: [],
  categories: [],
  cars: [],
  workTab: "verification"
};

const $ = (selector) => document.querySelector(selector);
const byId = (id) => document.getElementById(id);
const cleanKey = (value) => String(value).toLowerCase().replace(/[^a-z0-9]/g, "");

function field(row, name) {
  if (!row) return undefined;
  const key = Object.keys(row).find((candidate) => cleanKey(candidate) === cleanKey(name));
  return key ? row[key] : undefined;
}

async function uploadDocument(event) {
  event.preventDefault();
  const form = new FormData(event.currentTarget);
  try {
    await api("/api/verification", { method: "POST", body: form });
    event.currentTarget.reset();
    notify("Document uploaded. Staff will review it shortly.");
  } catch (error) {
    notify(error.message);
  }
}

async function sendFeedback(event) {
  event.preventDefault();
  const values = Object.fromEntries(new FormData(event.currentTarget));
  values.bookingId = Number(values.bookingId);
  values.rating = Number(values.rating);
  try {
    await api("/api/feedback", { method: "POST", body: JSON.stringify(values) });
    event.currentTarget.reset();
    notify("Thank you. Your feedback has been sent to the branch team.");
  } catch (error) {
    notify(error.message);
  }
}

async function api(url, options = {}) {
  const request = {
    credentials: "same-origin",
    ...options,
    headers: {
      ...(options.body instanceof FormData ? {} : { "Content-Type": "application/json" }),
      ...(options.headers || {})
    }
  };
  const response = await fetch(url, request);
  const type = response.headers.get("content-type") || "";
  const result = type.includes("application/json") ? await response.json() : await response.text();
  if (!response.ok) {
    throw new Error(result?.error || result?.message || `Request failed (${response.status}).`);
  }
  return result;
}

function notify(message) {
  const toast = byId("toast");
  toast.textContent = message;
  toast.classList.add("visible");
  clearTimeout(notify.timeout);
  notify.timeout = setTimeout(() => toast.classList.remove("visible"), 3200);
}

function formatMoney(value) {
  return `PKR ${Number(value || 0).toLocaleString("en-PK", { maximumFractionDigits: 0 })}`;
}

function formatDate(value) {
  if (!value) return "—";
  const date = new Date(value);
  return Number.isNaN(date.valueOf()) ? value : date.toLocaleString("en-PK", { dateStyle: "medium", timeStyle: "short" });
}

function defaultDate(offsetDays) {
  const date = new Date(Date.now() + offsetDays * 86400000);
  date.setMinutes(date.getMinutes() - date.getTimezoneOffset());
  return date.toISOString().slice(0, 16);
}

function roleName(role) {
  return (role || "Visitor").replaceAll("_", " ").toLowerCase().replace(/\b\w/g, (letter) => letter.toUpperCase());
}

async function boot() {
  byId("year").textContent = new Date().getFullYear();
  byId("start-date").value = defaultDate(2);
  byId("end-date").value = defaultDate(4);
  await Promise.all([loadLookups(), loadCars()]);
  try {
    state.user = await api("/api/auth/me");
  } catch {
    state.user = null;
  }
  updateAccount();
  if (state.user) {
    await Promise.all([loadBookings(), loadNotifications()]);
    renderRolePanels();
  }
  attachEvents();
}

async function loadLookups() {
  try {
    [state.branches, state.categories] = await Promise.all([api("/api/branches"), api("/api/categories")]);
    const citySelect = byId("city-filter");
    citySelect.querySelectorAll("option:not(:first-child)").forEach((option) => option.remove());
    const cities = [...new Set(state.branches.map((branch) => field(branch, "city")))];
    for (const city of cities) {
      const option = document.createElement("option");
      option.value = city;
      option.textContent = city;
      citySelect.append(option);
    }
    const pickupBranchSelect = byId("pickup-branch");
    pickupBranchSelect.querySelectorAll("option:not(:first-child)").forEach((option) => option.remove());
    for (const branch of state.branches) {
      const option = document.createElement("option");
      option.value = field(branch, "id");
      option.textContent = `${field(branch, "name")} · ${field(branch, "city")}`;
      pickupBranchSelect.append(option);
    }
    const categorySelect = byId("category-filter");
    categorySelect.querySelectorAll("option:not(:first-child)").forEach((option) => option.remove());
    for (const category of state.categories) {
      const option = document.createElement("option");
      option.value = field(category, "name");
      option.textContent = field(category, "name");
      categorySelect.append(option);
    }
    const returnSelect = byId("return-branch");
    returnSelect.querySelectorAll("option:not(:first-child)").forEach((option) => option.remove());
    for (const branch of state.branches) {
      const option = document.createElement("option");
      option.value = field(branch, "id");
      option.textContent = `${field(branch, "name")} · ${field(branch, "city")}`;
      returnSelect.append(option);
    }
  } catch (error) {
    notify(error.message);
  }
}

async function loadCars() {
  const params = new URLSearchParams();
  const city = byId("city-filter").value;
  const branchId = byId("pickup-branch").value;
  const category = byId("category-filter").value;
  const transmission = byId("transmission-filter").value;
  const maxPrice = byId("max-price").value;
  const startAt = byId("start-date").value;
  const endAt = byId("end-date").value;
  if (city) params.set("city", city);
  if (branchId) params.set("branchId", branchId);
  if (category) params.set("category", category);
  if (transmission) params.set("transmission", transmission);
  if (maxPrice) params.set("maxPrice", maxPrice);
  if (startAt && endAt) {
    params.set("startAt", startAt);
    params.set("endAt", endAt);
  }
  byId("car-grid").innerHTML = '<div class="loading-card">Checking branch availability…</div>';
  try {
    state.cars = await api(`/api/vehicles?${params}`);
    renderCars();
  } catch (error) {
    byId("car-grid").innerHTML = `<div class="empty-state">${escapeHtml(error.message)}</div>`;
  }
}

function renderCars() {
  byId("car-count").textContent = `${state.cars.length} ${state.cars.length === 1 ? "car" : "cars"}`;
  if (!state.cars.length) {
    byId("car-grid").innerHTML = '<div class="empty-state">No cars match those dates and filters. Try another branch or a different day.</div>';
    return;
  }
  byId("car-grid").innerHTML = state.cars.map((car) => {
    const id = field(car, "id");
    const photo = field(car, "photoUrl");
    const title = `${field(car, "make")} ${field(car, "model")}`;
    return `
      <article class="car-card">
        <div class="car-image">
          <span class="car-label">${escapeHtml(field(car, "category"))}</span>
          ${photo ? `<img src="${escapeAttr(photo)}" alt="${escapeAttr(title)}" onerror="this.remove()">` : ""}
          <span class="car-placeholder">${escapeHtml(field(car, "make"))}</span>
        </div>
        <div class="car-content">
          <div class="car-heading"><div><h3>${escapeHtml(title)}</h3><span class="car-subtitle">${escapeHtml(field(car, "registrationNo"))}</span></div>
            <div class="car-price">${formatMoney(field(car, "dailyRate"))}<small>per day</small></div>
          </div>
          <div class="car-details"><span>${escapeHtml(field(car, "transmission"))}</span><span>${escapeHtml(field(car, "city"))}</span><span>${Number(field(car, "odometerKm") || 0).toLocaleString()} km</span></div>
          <div class="car-footer"><span>${escapeHtml(field(car, "branch"))}</span><button class="button button-green" data-book="${id}">Book this car</button></div>
        </div>
      </article>`;
  }).join("");
}

function updateAccount() {
  const loggedIn = Boolean(state.user);
  document.querySelectorAll("[data-auth-only]").forEach((item) => { item.hidden = !loggedIn; });
  document.querySelectorAll("[data-staff-only]").forEach((item) => { item.hidden = !isStaff(); });
  document.querySelectorAll("[data-manager-only]").forEach((item) => { item.hidden = !isManager(); });
  byId("signin-link").hidden = loggedIn;
  byId("signout-button").hidden = !loggedIn;
  byId("signed-in-name").hidden = !loggedIn;
  byId("signed-in-name").textContent = loggedIn ? field(state.user, "name") : "";
  byId("profile-name").textContent = loggedIn ? field(state.user, "name") : "Guest";
  byId("profile-role").textContent = loggedIn ? roleName(field(state.user, "role")) : "Visitor";
  byId("profile-verification").textContent = loggedIn ? roleName(field(state.user, "verificationStatus")) : "—";
  byId("profile-account").textContent = loggedIn ? (field(state.user, "blacklisted") ? "Restricted" : "Active") : "Guest";
  byId("profile-description").textContent = loggedIn
    ? "Manage bookings and trip details from this account. Staff actions appear below when available."
    : "Browse cars without an account. Sign in when you're ready to book.";
  byId("verification-form").hidden = !loggedIn || field(state.user, "role") !== "CUSTOMER";
  byId("feedback-form").hidden = !loggedIn || field(state.user, "role") !== "CUSTOMER";
  byId("workbench").hidden = !isStaff();
  byId("reports").hidden = !isManager();
  byId("role-badge").textContent = loggedIn ? roleName(field(state.user, "role")) : "";
  if (loggedIn) byId("signin-link").hidden = true;
  updateLicenseExpiryRequirement();
}

function updateLicenseExpiryRequirement() {
  const isLicense = byId("verification-form").elements.type.value === "LICENSE";
  const expiry = byId("verification-form").elements.licenseExpiry;
  expiry.required = isLicense;
  expiry.disabled = !isLicense;
}

function isStaff() {
  return ["ADMIN", "BRANCH_STAFF", "FLEET_MANAGER"].includes(field(state.user, "role"));
}

function isManager() {
  return ["ADMIN", "FLEET_MANAGER"].includes(field(state.user, "role"));
}

function attachEvents() {
  byId("search-form").addEventListener("submit", (event) => {
    event.preventDefault();
    loadCars();
  });
  byId("login-form").addEventListener("submit", signIn);
  byId("register-form").addEventListener("submit", register);
  byId("verification-form").addEventListener("submit", uploadDocument);
  byId("verification-form").elements.type.addEventListener("change", updateLicenseExpiryRequirement);
  byId("feedback-form").addEventListener("submit", sendFeedback);
  byId("signout-button").addEventListener("click", signOut);
  byId("refresh-bookings").addEventListener("click", loadBookings);
  byId("notification-button").addEventListener("click", showNotifications);
  byId("mark-all-read").addEventListener("click", markAllNotificationsRead);
  document.querySelectorAll("[data-dialog-close]").forEach((button) => {
    button.addEventListener("click", () => byId(button.dataset.dialogClose).close());
  });
  byId("notification-list").addEventListener("click", handleNotificationAction);
  document.querySelectorAll("[data-tab]").forEach((tab) => tab.addEventListener("click", () => selectAccountTab(tab.dataset.tab)));
  document.querySelectorAll("[data-worktab]").forEach((tab) => tab.addEventListener("click", () => selectWorkTab(tab.dataset.worktab)));
  byId("car-grid").addEventListener("click", (event) => {
    const button = event.target.closest("[data-book]");
    if (button) bookCar(Number(button.dataset.book));
  });
  byId("booking-list").addEventListener("click", handleBookingAction);
  byId("workbench-content").addEventListener("submit", handleWorkbenchSubmit);
  byId("workbench-content").addEventListener("click", handleWorkbenchAction);
}

async function signIn(event) {
  event.preventDefault();
  const form = Object.fromEntries(new FormData(event.currentTarget));
  try {
    state.user = await api("/api/auth/login", { method: "POST", body: JSON.stringify(form) });
    updateAccount();
    await Promise.all([loadBookings(), loadNotifications()]);
    renderRolePanels();
    notify(`Welcome back, ${field(state.user, "name")}.`);
  } catch (error) {
    notify(error.message);
  }
}

async function register(event) {
  event.preventDefault();
  const form = Object.fromEntries(new FormData(event.currentTarget));
  try {
    state.user = await api("/api/auth/register", { method: "POST", body: JSON.stringify(form) });
    updateAccount();
    await Promise.all([loadBookings(), loadNotifications()]);
    notify("Your account is ready. Upload CNIC and licence documents for verification.");
  } catch (error) {
    notify(error.message);
  }
}

async function signOut() {
  try {
    await api("/api/auth/logout", { method: "POST" });
  } finally {
    state.user = null;
    byId("booking-list").innerHTML = '<div class="empty-state">Sign in to see bookings and trip updates.</div>';
    byId("workbench-content").innerHTML = "";
    byId("dashboard-cards").innerHTML = "";
    updateAccount();
    notify("You have been signed out.");
  }
}

function selectAccountTab(tabName) {
  document.querySelectorAll("[data-tab]").forEach((tab) => tab.classList.toggle("active", tab.dataset.tab === tabName));
  byId("login-form").hidden = tabName !== "login";
  byId("register-form").hidden = tabName !== "register";
}

async function bookCar(vehicleId) {
  if (!state.user) {
    location.hash = "account";
    notify("Sign in with a customer account to book a car.");
    return;
  }
  if (field(state.user, "role") !== "CUSTOMER") {
    notify("Bookings can be placed from a customer account.");
    return;
  }
  const car = state.cars.find((item) => Number(field(item, "id")) === vehicleId);
  if (!car) return;
  const withDriver = window.confirm("Book this car with a driver? Select Cancel for self-drive.");
  const defaultBranch = Number(field(car, "branchId"));
  const returnBranch = Number(byId("return-branch").value) || defaultBranch;
  try {
    const booking = await api("/api/bookings", {
      method: "POST",
      body: JSON.stringify({
        vehicleId,
        pickupBranchId: defaultBranch,
        returnBranchId: returnBranch,
        startsAt: byId("start-date").value,
        endsAt: byId("end-date").value,
        withDriver
      })
    });
    notify(`Booking ${field(booking, "id")} confirmed. Simulated deposit: ${formatMoney(field(booking, "deposit"))}.`);
    await Promise.all([loadBookings(), loadCars()]);
  } catch (error) {
    notify(error.message);
  }
}

async function loadBookings() {
  if (!state.user) return;
  try {
    const bookings = await api("/api/bookings");
    renderBookings(bookings);
  } catch (error) {
    notify(error.message);
  }
}

function renderBookings(bookings) {
  if (!bookings.length) {
    byId("booking-list").innerHTML = '<div class="empty-state">Nothing booked yet. Pick a car above to get started.</div>';
    return;
  }
  const role = field(state.user, "role");
  byId("booking-list").innerHTML = bookings.map((booking) => {
    const status = field(booking, "status");
    const buttons = [];
    if (role === "CUSTOMER" && status === "BOOKED") buttons.push(`<button class="button button-outline" data-booking-action="cancel" data-id="${field(booking, "id")}">Cancel</button>`);
    if (["ACTIVE", "RETURNED"].includes(status) && role !== "DRIVER") buttons.push(`<button class="button button-outline" data-booking-action="photos" data-id="${field(booking, "id")}">Inspection photos</button>`);
    if (["ACTIVE", "RETURNED"].includes(status) && role !== "DRIVER") buttons.push(`<button class="button button-outline" data-booking-action="photos" data-id="${field(booking, "id")}">Inspection photos</button>`);
    if (isStaff() && status === "BOOKED") {
      buttons.push(`<button class="button button-outline" data-booking-action="assign" data-id="${field(booking, "id")}">Assign driver</button>`);
      buttons.push(`<button class="button button-green" data-booking-action="pickup" data-id="${field(booking, "id")}">Record pickup</button>`);
    }
    if (isStaff() && status === "ACTIVE") buttons.push(`<button class="button button-green" data-booking-action="return" data-id="${field(booking, "id")}">Record return</button>`);
    if (role === "DRIVER" && ["BOOKED", "ACTIVE"].includes(status)) buttons.push(`<button class="button button-outline" data-booking-action="trip" data-id="${field(booking, "id")}">Update trip</button>`);
    if (status === "RETURNED" && role !== "DRIVER") buttons.push(`<button class="button button-outline" data-booking-action="invoice" data-id="${field(booking, "id")}">View invoice</button>`);
    return `<article class="booking-card">
      <div><h3>${escapeHtml(field(booking, "vehicle"))}</h3><p>Booking #${field(booking, "id")} · ${escapeHtml(field(booking, "customer"))}</p></div>
      <div><p>${escapeHtml(field(booking, "pickupCity"))} → ${escapeHtml(field(booking, "returnCity"))}</p><p>${formatDate(field(booking, "startsAt"))}</p></div>
      <div><p class="booking-status">${roleName(status)}${role === "DRIVER" && field(booking, "tripStatus") ? ` · ${roleName(field(booking, "tripStatus"))}` : ""}</p><p>Deposit ${formatMoney(field(booking, "deposit"))}${field(booking, "invoiceTotal") ? ` · Bill ${formatMoney(field(booking, "invoiceTotal"))}` : ""}</p></div>
      <div class="booking-actions">${buttons.join("")}</div>
    </article>`;
  }).join("");
}

async function handleBookingAction(event) {
  const button = event.target.closest("[data-booking-action]");
  if (!button) return;
  const id = Number(button.dataset.id);
  const action = button.dataset.bookingAction;
  try {
    if (action === "cancel") {
      await api(`/api/bookings/${id}/cancel`, { method: "POST" });
      notify("Booking cancelled.");
    } else if (action === "assign") {
      const drivers = await api("/api/drivers");
      if (!drivers.length) throw new Error("No driver accounts are available.");
      const choices = drivers.map((driver) => `${field(driver, "id")}: ${field(driver, "name")}`).join("\n");
      const selected = window.prompt(`Enter the driver ID to assign:\n${choices}`);
      if (!selected) return;
      await api(`/api/bookings/${id}/driver`, { method: "PUT", body: JSON.stringify({ driverId: selected }) });
      notify("Driver assigned.");
    } else if (action === "pickup") {
      const fuelPercent = Number(window.prompt("Fuel level at pickup (0–100)", "100"));
      const odometer = Number(window.prompt("Odometer reading in kilometres", "0"));
      const notes = window.prompt("Condition notes (optional)", "") || "";
      if (!window.confirm("Has the customer accepted the digital agreement?")) return;
      await api(`/api/bookings/${id}/pickup`, {
        method: "PUT",
        body: JSON.stringify({ fuelPercent, odometer, notes, agreementAccepted: true })
      });
      notify("Pickup inspection saved.");
      chooseInspectionPhotos(id, "PICKUP");
    } else if (action === "return") {
      const fuelPercent = Number(window.prompt("Fuel level at return (0–100)", "100"));
      const odometer = Number(window.prompt("Odometer reading in kilometres", "0"));
      const notes = window.prompt("Return condition notes (optional)", "") || "";
      const damageCharge = Number(window.prompt("Damage charge in PKR, or 0", "0"));
      const invoice = await api(`/api/bookings/${id}/return`, {
        method: "PUT",
        body: JSON.stringify({ fuelPercent, odometer, notes, damageCharge })
      });
      notify(`Return saved. Bill ${formatMoney(field(invoice, "total"))}; refund ${formatMoney(field(invoice, "refund"))}.`);
      chooseInspectionPhotos(id, "RETURN");
    } else if (action === "trip") {
      const status = window.prompt("Trip status: ON_THE_WAY, ARRIVED or COMPLETED", "ON_THE_WAY");
      if (!status) return;
      await api(`/api/driver/trips/${id}/status`, { method: "PUT", body: JSON.stringify({ status }) });
      notify("Trip update sent.");
    } else if (action === "invoice") {
      const invoice = await api(`/api/bookings/${id}/invoice`);
      window.alert([
        `Pakistan Car Rentals · Invoice #${field(invoice, "id")}`,
        `Rent: ${formatMoney(field(invoice, "rent"))}`,
        `Driver: ${formatMoney(field(invoice, "driverCharge"))}`,
        `Late fine: ${formatMoney(field(invoice, "lateFine"))}`,
        `Fuel: ${formatMoney(field(invoice, "fuelCharge"))}`,
        `Extra mileage: ${formatMoney(field(invoice, "mileageCharge"))}`,
        `Branch transfer: ${formatMoney(field(invoice, "transferFee"))}`,
        `Damage: ${formatMoney(field(invoice, "damageCharge"))}`,
        `Total: ${formatMoney(field(invoice, "total"))}`,
        `Deposit: ${formatMoney(field(invoice, "deposit"))}`,
        `Refund: ${formatMoney(field(invoice, "refund"))}`,
        `Balance due: ${formatMoney(field(invoice, "balanceDue"))}`
      ].join("\n"));
    } else if (action === "photos") {
      await showInspectionPhotos(id);
    }
    await Promise.all([loadBookings(), loadCars()]);
  } catch (error) {
    notify(error.message);
  }
}

function chooseInspectionPhotos(bookingId, stage) {
  if (!window.confirm("Would you like to attach inspection photos?")) return;
  const input = document.createElement("input");
  input.type = "file";
  input.accept = ".jpg,.jpeg,.png,.webp";
  input.multiple = true;
  input.hidden = true;
  document.body.append(input);
  input.addEventListener("change", async () => {
    if (!input.files.length) {
      input.remove();
      return;
    }
    const form = new FormData();
    form.append("stage", stage);
    Array.from(input.files).slice(0, 5).forEach((file) => form.append("files", file));
    try {
      await api(`/api/bookings/${bookingId}/inspection-photos`, { method: "POST", body: form });
      notify("Inspection photos saved.");
    } catch (error) {
      notify(error.message);
    } finally {
      input.remove();
    }
  }, { once: true });
  input.addEventListener("cancel", () => input.remove(), { once: true });
  input.click();
}

async function loadNotifications() {
  if (!state.user) return;
  try {
    const items = await api("/api/notifications");
    const unread = items.filter((item) => !field(item, "isRead")).length;
    byId("notice-count").textContent = unread ? String(unread) : "";
    state.notifications = items;
  } catch {
    state.notifications = [];
  }
}

async function showNotifications() {
  await loadNotifications();
  const items = state.notifications || [];
  byId("notification-list").innerHTML = items.length ? items.map((item) => `
    <article class="notification-item ${field(item, "isRead") ? "" : "unread"}">
      <div><p>${escapeHtml(field(item, "message"))}</p><small>${formatDate(field(item, "createdAt"))}</small></div>
      ${field(item, "isRead") ? "" : `<button class="button button-outline" data-notification-read="${field(item, "id")}">Mark read</button>`}
    </article>`).join("") : '<div class="empty-state">No notifications yet.</div>';
  if (!byId("notification-dialog").open) byId("notification-dialog").showModal();
}

async function handleNotificationAction(event) {
  const button = event.target.closest("[data-notification-read]");
  if (!button) return;
  try {
    await api(`/api/notifications/${button.dataset.notificationRead}/read`, { method: "PUT" });
    await loadNotifications();
    showNotifications();
  } catch (error) {
    notify(error.message);
  }
}

async function markAllNotificationsRead() {
  try {
    await api("/api/notifications/read-all", { method: "PUT" });
    await loadNotifications();
    showNotifications();
  } catch (error) {
    notify(error.message);
  }
}

async function showInspectionPhotos(bookingId) {
  try {
    const photos = await api(`/api/bookings/${bookingId}/inspection-photos`);
    byId("inspection-gallery").innerHTML = photos.length ? photos.map((photo) => `
      <figure><img class="inspection-photo" src="/api/inspection-photos/${field(photo, "id")}/file" alt="${escapeAttr(roleName(field(photo, "stage")))} inspection"><figcaption>${escapeHtml(roleName(field(photo, "stage")))} · ${formatDate(field(photo, "createdAt"))}</figcaption></figure>`).join("")
      : '<div class="empty-state">There are no inspection photos attached to this rental.</div>';
    byId("inspection-dialog").showModal();
  } catch (error) {
    notify(error.message);
  }
}

function renderRolePanels() {
  if (!state.user) return;
  const role = field(state.user, "role");
  state.workTab = role === "FLEET_MANAGER" ? "fleet" : "verification";
  document.querySelectorAll("[data-worktab]").forEach((tab) => {
    tab.hidden = (tab.dataset.worktab === "verification" && !["ADMIN", "BRANCH_STAFF"].includes(role))
      || (tab.dataset.worktab === "feedback" && !["ADMIN", "BRANCH_STAFF"].includes(role))
      || (["fleet", "maintenance"].includes(tab.dataset.worktab) && !["ADMIN", "FLEET_MANAGER"].includes(role));
  });
  document.querySelectorAll("[data-worktab]").forEach((tab) => tab.classList.toggle("active", tab.dataset.worktab === state.workTab));
  renderWorkbench();
  loadDashboard();
}

function selectWorkTab(tabName) {
  state.workTab = tabName;
  document.querySelectorAll("[data-worktab]").forEach((tab) => tab.classList.toggle("active", tab.dataset.worktab === tabName));
  renderWorkbench();
}

async function renderWorkbench() {
  if (!isStaff()) return;
  const panel = byId("workbench-content");
  panel.innerHTML = '<div class="loading-card">Loading workspace…</div>';
  try {
    if (state.workTab === "verification") {
      const [documents, users] = await Promise.all([api("/api/verification"), api("/api/staff/customers")]);
      panel.innerHTML = verificationPanel(documents, users);
    } else if (state.workTab === "fleet") {
      const [cars, users] = await Promise.all([
        api("/api/fleet/vehicles"),
        field(state.user, "role") === "ADMIN" ? api("/api/admin/users") : Promise.resolve([])
      ]);
      panel.innerHTML = fleetPanel(cars, users);
    } else if (state.workTab === "maintenance") {
      const [records, cars] = await Promise.all([api("/api/maintenance"), api("/api/fleet/vehicles")]);
      panel.innerHTML = maintenancePanel(records, cars);
    } else {
      const feedback = await api("/api/feedback");
      panel.innerHTML = feedbackPanel(feedback);
    }
  } catch (error) {
    panel.innerHTML = `<div class="empty-state">${escapeHtml(error.message)}</div>`;
  }
}

function verificationPanel(documents, users) {
  const rows = documents.map((doc) => `<tr>
    <td>${escapeHtml(field(doc, "name"))}<br><span>${escapeHtml(field(doc, "email"))}</span></td>
    <td>${escapeHtml(field(doc, "documentType"))}</td>
    <td>${roleName(field(doc, "status"))}</td>
    <td><a class="text-link" href="/api/verification/${field(doc, "id")}/file" target="_blank" rel="noopener">Open file ↗</a></td>
    <td>${field(doc, "status") === "PENDING" ? `<button class="button button-green" data-doc-review="APPROVED" data-id="${field(doc, "id")}">Approve</button> <button class="button button-outline" data-doc-review="REJECTED" data-id="${field(doc, "id")}">Reject</button>` : "—"}</td>
  </tr>`).join("");
  const customers = users.filter((user) => field(user, "role") === "CUSTOMER").map((user) => `
    <tr><td>${escapeHtml(field(user, "name"))}</td><td>${escapeHtml(field(user, "email"))}</td>
      <td>${roleName(field(user, "verificationStatus"))}</td><td>${field(user, "blacklisted") ? "Blacklisted" : "Active"}</td>
      <td><button class="button button-outline" data-blacklist="${field(user, "id")}" data-value="${!field(user, "blacklisted")}">${field(user, "blacklisted") ? "Unblock" : "Blacklist"}</button></td></tr>`).join("");
  return `<div class="panel-grid">
    <div class="panel-card metric-wide"><h3>Customer document review</h3><p class="form-hint">Open the private file, then approve or reject it. A customer needs an approved CNIC and licence for self-drive.</p>
      <div class="table-wrap"><table class="data-table"><thead><tr><th>Customer</th><th>Document</th><th>Status</th><th>File</th><th>Review</th></tr></thead><tbody>${rows || '<tr><td colspan="5">No documents have been submitted.</td></tr>'}</tbody></table></div></div>
    <div class="panel-card metric-wide"><h3>Customer account controls</h3><div class="table-wrap"><table class="data-table"><thead><tr><th>Name</th><th>Email</th><th>Verification</th><th>Account</th><th></th></tr></thead><tbody>${customers || '<tr><td colspan="5">No customer accounts yet.</td></tr>'}</tbody></table></div></div>
  </div>`;
}

function fleetPanel(cars, users) {
  const carRows = cars.map((car) => `<tr><td>${escapeHtml(field(car, "make"))} ${escapeHtml(field(car, "model"))}<br><span>${escapeHtml(field(car, "registrationNo"))}</span></td>
    <td>${escapeHtml(field(car, "category"))}</td><td>${escapeHtml(field(car, "city"))}</td><td>${formatMoney(field(car, "dailyRate"))}</td>
    <td>${roleName(field(car, "status"))}</td><td><button class="button button-outline" data-vehicle-edit="${field(car, "id")}">Edit</button> <button class="button button-outline" data-vehicle-remove="${field(car, "id")}">Remove</button></td></tr>`).join("");
  const branchOptions = state.branches.map((branch) => `<option value="${field(branch, "id")}">${escapeHtml(field(branch, "name"))}</option>`).join("");
  const categoryOptions = state.categories.map((category) => `<option value="${field(category, "id")}">${escapeHtml(field(category, "name"))}</option>`).join("");
  const adminForms = field(state.user, "role") === "ADMIN" ? `
    <form class="form-stack" data-form="staff-user">
      <label>Name<input name="name" required></label><label>Email<input name="email" type="email" required></label>
      <label>Password<input name="password" type="password" minlength="8" required></label>
      <label>Role<select name="role"><option>BRANCH_STAFF</option><option>DRIVER</option><option>FLEET_MANAGER</option><option>ADMIN</option></select></label>
      <label>Branch<select name="branchId"><option value="">No branch</option>${branchOptions}</select></label>
      <button class="button button-green">Create staff account</button>
    </form>
    <form class="form-stack" data-form="branch">
      <label>Branch name<input name="name" required></label><label>City<input name="city" required></label>
      <label>Address<input name="address" required></label><label>One-way return fee (PKR)<input name="transferFee" type="number" min="0" value="0"></label>
      <button class="button button-outline">Add branch</button>
    </form>
    <form class="form-stack" data-form="category">
      <label>Category name<input name="name" required></label><label>Description<input name="description"></label>
      <button class="button button-outline">Add category</button>
    </form>` : "";
  const adminLists = field(state.user, "role") === "ADMIN" ? `
    <div class="panel-card metric-wide"><h3>Branches</h3><div class="table-wrap"><table class="data-table"><thead><tr><th>Branch</th><th>City</th><th>Address</th><th>Transfer fee</th><th></th></tr></thead><tbody>${state.branches.map((branch) => `<tr><td>${escapeHtml(field(branch, "name"))}</td><td>${escapeHtml(field(branch, "city"))}</td><td>${escapeHtml(field(branch, "address"))}</td><td>${formatMoney(field(branch, "transferFee"))}</td><td><button class="button button-outline" data-branch-edit="${field(branch, "id")}">Edit</button> <button class="button button-outline" data-branch-remove="${field(branch, "id")}">Remove</button></td></tr>`).join("")}</tbody></table></div></div>
    <div class="panel-card metric-wide"><h3>Vehicle categories</h3><div class="table-wrap"><table class="data-table"><thead><tr><th>Category</th><th>Description</th><th></th></tr></thead><tbody>${state.categories.map((category) => `<tr><td>${escapeHtml(field(category, "name"))}</td><td>${escapeHtml(field(category, "description"))}</td><td><button class="button button-outline" data-category-edit="${field(category, "id")}">Edit</button> <button class="button button-outline" data-category-remove="${field(category, "id")}">Remove</button></td></tr>`).join("")}</tbody></table></div></div>` : "";
  return `<div class="panel-grid">
    <div class="panel-card"><h3>Add a vehicle</h3><form class="form-stack" data-form="vehicle">
      <label>Make<input name="make" placeholder="Toyota" required></label><label>Model<input name="model" required></label>
      <label>Registration number<input name="registrationNo" required></label>
      <label>Category<select name="categoryId">${categoryOptions}</select></label>
      <label>Branch<select name="branchId">${branchOptions}</select></label>
      <label>Daily rate (PKR)<input name="dailyRate" type="number" min="1" required></label>
      <label>Transmission<select name="transmission"><option>AUTOMATIC</option><option>MANUAL</option></select></label>
      <label>Vehicle photo<input name="photo" type="file" accept=".jpg,.jpeg,.png,.webp"></label>
      <label>Odometer (km)<input name="odometerKm" type="number" min="0" value="0"></label>
      <button class="button button-green">Save vehicle</button>
    </form></div>
    <div class="panel-card"><h3>Fleet accounts and setup</h3><p class="form-hint">Admin account can also create role accounts, branches and vehicle categories.</p>${adminForms || '<p class="form-hint">Ask an admin to manage accounts, branches and categories.</p>'}</div>
    <div class="panel-card metric-wide"><h3>Vehicles</h3><div class="table-wrap"><table class="data-table"><thead><tr><th>Vehicle</th><th>Category</th><th>City</th><th>Rate</th><th>Status</th><th></th></tr></thead><tbody>${carRows}</tbody></table></div></div>
    ${field(state.user, "role") === "ADMIN" ? `<div class="panel-card metric-wide"><h3>User accounts</h3><div class="table-wrap"><table class="data-table"><thead><tr><th>Name</th><th>Email</th><th>Role</th><th>Verification</th><th>Account</th><th>Manage</th></tr></thead><tbody>${users.map((user) => `<tr><td>${escapeHtml(field(user, "name"))}</td><td>${escapeHtml(field(user, "email"))}</td><td>${roleName(field(user, "role"))}</td><td>${roleName(field(user, "verificationStatus"))}</td><td>${field(user, "blacklisted") ? "Blacklisted" : "Active"}</td><td>${field(user, "role") === "CUSTOMER" ? `<button class="button button-outline" data-blacklist="${field(user, "id")}" data-value="${!field(user, "blacklisted")}">${field(user, "blacklisted") ? "Unblock" : "Blacklist"}</button>` : ""} <button class="button button-outline" data-user-edit="${field(user, "id")}">Edit</button> <button class="button button-outline" data-user-remove="${field(user, "id")}">Remove</button></td></tr>`).join("")}</tbody></table></div></div>` : ""}
    ${adminLists}
  </div>`;
}

function maintenancePanel(records, cars) {
  const options = cars.filter((car) => field(car, "status") !== "UNDER_MAINTENANCE")
    .map((car) => `<option value="${field(car, "id")}">${escapeHtml(field(car, "make"))} ${escapeHtml(field(car, "model"))} · ${escapeHtml(field(car, "registrationNo"))}</option>`).join("");
  const rows = records.map((record) => `<tr><td>${escapeHtml(field(record, "make"))} ${escapeHtml(field(record, "model"))}<br><span>${escapeHtml(field(record, "registrationNo"))}</span></td>
    <td>${escapeHtml(field(record, "details"))}</td><td>${field(record, "scheduledDate") || "—"}</td>
    <td>${roleName(field(record, "status"))}</td><td>${field(record, "status") === "SCHEDULED" ? `<button class="button button-green" data-maintenance-complete="${field(record, "id")}">Complete</button>` : "—"}</td></tr>`).join("");
  return `<div class="panel-grid"><div class="panel-card"><h3>Schedule maintenance</h3><form class="form-stack" data-form="maintenance">
    <label>Vehicle<select name="vehicleId">${options}</select></label><label>Work required<input name="details" required></label>
    <label>Scheduled date<input name="scheduledDate" type="date"></label><label>Service due at (km)<input name="scheduledOdometer" type="number" min="0"></label>
    <button class="button button-green">Add service reminder</button></form></div>
    <div class="panel-card"><h3>Maintenance history</h3><div class="table-wrap"><table class="data-table"><thead><tr><th>Vehicle</th><th>Work</th><th>Due</th><th>Status</th><th></th></tr></thead><tbody>${rows || '<tr><td colspan="5">No maintenance scheduled.</td></tr>'}</tbody></table></div></div></div>`;
}

function feedbackPanel(items) {
  const rows = items.map((item) => `<tr><td>${escapeHtml(field(item, "customer"))}</td><td>${field(item, "rating")} / 5</td>
    <td>${escapeHtml(field(item, "message") || "—")}</td><td>${roleName(field(item, "complaintStatus"))}</td>
    <td>${field(item, "complaintStatus") === "OPEN" ? `<button class="button button-green" data-feedback-resolve="${field(item, "id")}">Resolve</button>` : "—"}</td></tr>`).join("");
  return `<div class="panel-card"><h3>Feedback & complaints</h3><div class="table-wrap"><table class="data-table"><thead><tr><th>Customer</th><th>Rating</th><th>Message</th><th>Status</th><th></th></tr></thead><tbody>${rows || '<tr><td colspan="5">No feedback has been submitted.</td></tr>'}</tbody></table></div></div>`;
}

async function handleWorkbenchSubmit(event) {
  const form = event.target.closest("form[data-form]");
  if (!form) return;
  event.preventDefault();
  const values = Object.fromEntries(new FormData(form));
  const type = form.dataset.form;
  const routes = {
    vehicle: ["/api/fleet/vehicles", "POST"],
    "staff-user": ["/api/admin/users", "POST"],
    branch: ["/api/admin/branches", "POST"],
    category: ["/api/admin/categories", "POST"],
    maintenance: ["/api/maintenance", "POST"]
  };
  const [url, method] = routes[type] || [];
  if (!url) return;
  try {
    if (type === "vehicle" || type === "maintenance") {
      for (const key of ["dailyRate", "odometerKm", "vehicleId", "branchId", "categoryId", "scheduledOdometer"]) {
        if (values[key] === "") delete values[key];
      }
      for (const key of ["dailyRate", "odometerKm", "vehicleId", "branchId", "categoryId", "scheduledOdometer"]) {
        if (values[key] !== undefined) values[key] = Number(values[key]);
      }
    }
    if (type === "vehicle") {
      const photo = values.photo;
      delete values.photo;
      if (photo instanceof File && photo.size > 0) {
        const photoForm = new FormData();
        photoForm.append("file", photo);
        const uploaded = await api("/api/fleet/vehicles/photos", { method: "POST", body: photoForm });
        values.photoUrl = field(uploaded, "photoUrl");
      }
    }
    if (type === "staff-user" && !values.branchId) delete values.branchId;
    await api(url, { method, body: JSON.stringify(values) });
    notify("Saved successfully.");
    if (type === "branch" || type === "category") await loadLookups();
    await renderWorkbench();
    if (type === "vehicle" || type === "maintenance") await loadCars();
  } catch (error) {
    notify(error.message);
  }
}

async function handleWorkbenchAction(event) {
  const review = event.target.closest("[data-doc-review]");
  const blacklist = event.target.closest("[data-blacklist]");
  const complete = event.target.closest("[data-maintenance-complete]");
  const resolve = event.target.closest("[data-feedback-resolve]");
  try {
    if (review) {
      const note = window.prompt("Optional note for this customer:", "") || "";
      await api(`/api/verification/${review.dataset.id}`, {
        method: "PUT",
        body: JSON.stringify({ status: review.dataset.docReview, note })
      });
      notify("Document review saved.");
    } else if (blacklist) {
      await api(`/api/admin/users/${blacklist.dataset.blacklist}/blacklist`, {
        method: "PUT",
        body: JSON.stringify({ blacklisted: blacklist.dataset.value === "true" })
      });
      notify("Customer account updated.");
    } else if (complete) {
      await api(`/api/maintenance/${complete.dataset.maintenanceComplete}/complete`, { method: "PUT" });
      notify("Maintenance marked complete.");
    } else if (resolve) {
      await api(`/api/feedback/${resolve.dataset.feedbackResolve}/resolve`, { method: "PUT" });
      notify("Complaint marked resolved.");
    } else if (event.target.closest("[data-vehicle-edit]")) {
      await editVehicle(event.target.closest("[data-vehicle-edit]").dataset.vehicleEdit);
    } else if (event.target.closest("[data-vehicle-remove]")) {
      const id = event.target.closest("[data-vehicle-remove]").dataset.vehicleRemove;
      if (!window.confirm("Remove this vehicle from the fleet?")) return;
      await api(`/api/fleet/vehicles/${id}`, { method: "DELETE" });
      notify("Vehicle removed.");
    } else if (event.target.closest("[data-user-edit]")) {
      await editUser(event.target.closest("[data-user-edit]").dataset.userEdit);
    } else if (event.target.closest("[data-user-remove]")) {
      const id = event.target.closest("[data-user-remove]").dataset.userRemove;
      if (!window.confirm("Remove this account? Accounts with rental or document history are kept for records.")) return;
      await api(`/api/admin/users/${id}`, { method: "DELETE" });
      notify("Account removed.");
    } else if (event.target.closest("[data-branch-edit]")) {
      await editBranch(event.target.closest("[data-branch-edit]").dataset.branchEdit);
    } else if (event.target.closest("[data-branch-remove]")) {
      const id = event.target.closest("[data-branch-remove]").dataset.branchRemove;
      if (!window.confirm("Remove this branch? Branches referenced by vehicles, staff, or bookings cannot be removed.")) return;
      await api(`/api/admin/branches/${id}`, { method: "DELETE" });
      await loadLookups();
      notify("Branch removed.");
    } else if (event.target.closest("[data-category-edit]")) {
      await editCategory(event.target.closest("[data-category-edit]").dataset.categoryEdit);
    } else if (event.target.closest("[data-category-remove]")) {
      const id = event.target.closest("[data-category-remove]").dataset.categoryRemove;
      if (!window.confirm("Remove this vehicle category? Categories used by vehicles cannot be removed.")) return;
      await api(`/api/admin/categories/${id}`, { method: "DELETE" });
      await loadLookups();
      notify("Category removed.");
    } else {
      return;
    }
    await renderWorkbench();
    await loadCars();
  } catch (error) {
    notify(error.message);
  }
}

async function editVehicle(id) {
  const vehicle = await api("/api/fleet/vehicles");
  const item = vehicle.find((car) => String(field(car, "id")) === String(id));
  if (!item) throw new Error("Vehicle not found.");
  const make = window.prompt("Make", field(item, "make"));
  if (make === null) return;
  const model = window.prompt("Model", field(item, "model"));
  if (model === null) return;
  const registrationNo = window.prompt("Registration number", field(item, "registrationNo"));
  if (registrationNo === null) return;
  const dailyRate = window.prompt("Daily rate in PKR", field(item, "dailyRate"));
  if (dailyRate === null) return;
  const photoUrl = window.prompt("Photo URL (leave empty for illustration)", field(item, "photoUrl") || "");
  if (photoUrl === null) return;
  await api(`/api/fleet/vehicles/${id}`, {
    method: "PUT",
    body: JSON.stringify({
      make, model, registrationNo, dailyRate: Number(dailyRate), photoUrl,
      categoryId: field(item, "categoryId") || state.categories.find((category) => field(category, "name") === field(item, "category"))?.id,
      branchId: field(item, "branchId"),
      transmission: field(item, "transmission"),
      odometerKm: field(item, "odometerKm")
    })
  });
  notify("Vehicle updated.");
}

async function editUser(id) {
  const users = await api("/api/admin/users");
  const user = users.find((item) => String(field(item, "id")) === String(id));
  if (!user) throw new Error("Account not found.");
  const name = window.prompt("Name", field(user, "name"));
  if (name === null) return;
  const phone = window.prompt("Phone", field(user, "phone") || "");
  if (phone === null) return;
  const roles = ["CUSTOMER", "BRANCH_STAFF", "DRIVER", "FLEET_MANAGER", "ADMIN"];
  const role = window.prompt(`Role (${roles.join(", ")})`, field(user, "role"));
  if (role === null) return;
  const branchDefault = field(user, "branchId") || "";
  const branchId = window.prompt(`Branch ID or blank for none:\n${state.branches.map((branch) => `${field(branch, "id")}: ${field(branch, "name")}`).join("\n")}`, branchDefault);
  if (branchId === null) return;
  await api(`/api/admin/users/${id}`, {
    method: "PUT",
    body: JSON.stringify({ name, phone, role: role.toUpperCase(), branchId: branchId || null })
  });
  notify("Account updated.");
}

async function editBranch(id) {
  const branch = state.branches.find((item) => String(field(item, "id")) === String(id));
  if (!branch) throw new Error("Branch not found.");
  const name = window.prompt("Branch name", field(branch, "name"));
  if (name === null) return;
  const city = window.prompt("City", field(branch, "city"));
  if (city === null) return;
  const address = window.prompt("Address", field(branch, "address"));
  if (address === null) return;
  const transferFee = window.prompt("Return transfer fee in PKR", field(branch, "transferFee"));
  if (transferFee === null) return;
  await api(`/api/admin/branches/${id}`, {
    method: "PUT",
    body: JSON.stringify({ name, city, address, transferFee: Number(transferFee) })
  });
  await loadLookups();
  notify("Branch updated.");
}

async function editCategory(id) {
  const category = state.categories.find((item) => String(field(item, "id")) === String(id));
  if (!category) throw new Error("Category not found.");
  const name = window.prompt("Category name", field(category, "name"));
  if (name === null) return;
  const description = window.prompt("Description", field(category, "description") || "");
  if (description === null) return;
  await api(`/api/admin/categories/${id}`, {
    method: "PUT",
    body: JSON.stringify({ name, description })
  });
  await loadLookups();
  notify("Category updated.");
}

async function loadDashboard() {
  try {
    const data = await api("/api/dashboard");
    const role = field(state.user, "role");
    const roleLabels = role === "CUSTOMER" ? [
      ["My bookings", field(data, "totalBookings")],
      ["Active rentals", field(data, "activeRentals")],
      ["Documents to review", field(data, "pendingDocuments")]
    ] : role === "DRIVER" ? [
      ["Assigned trips", field(data, "assignedTrips")],
      ["Completed trips", field(data, "completedTrips")]
    ] : role === "BRANCH_STAFF" ? [
      ["Pickups today", field(data, "pickupsToday")],
      ["Returns due", field(data, "returnsDue")],
      ["Documents pending", field(data, "pendingDocuments")],
      ["Open complaints", field(data, "openComplaints")]
    ] : [];
    byId("role-dashboard").innerHTML = roleLabels.map(([label, value]) => `
      <div class="role-metric"><span>${label}</span><strong>${Number(value || 0).toLocaleString()}</strong></div>`).join("");
    if (!isManager()) return;
    const items = [
      ["Active rentals", field(data, "activeRentals")],
      ["Late returns", field(data, "lateRentals")],
      ["Pending maintenance", field(data, "pendingMaintenance")]
    ];
    const revenue = field(data, "revenueByCity") || [];
    const popular = field(data, "mostRented") || [];
    const fleet = field(data, "fleetUsage") || [];
    byId("dashboard-cards").innerHTML = `
      ${items.map(([label, value]) => `<article class="metric-card"><span>${label}</span><strong>${Number(value || 0).toLocaleString()}</strong></article>`).join("")}
      <article class="metric-card metric-wide"><span>Revenue by branch</span><div class="metric-list">${revenue.map((row) => `<div class="metric-row"><span>${escapeHtml(field(row, "branch"))} · ${escapeHtml(field(row, "city"))}</span><strong>${formatMoney(field(row, "revenue"))}</strong></div>`).join("") || "<span>No completed rentals yet.</span>"}</div></article>
      <article class="metric-card"><span>Most rented vehicles</span><div class="metric-list">${popular.map((row) => `<div class="metric-row"><span>${escapeHtml(field(row, "vehicle"))}</span><strong>${field(row, "rentals")}</strong></div>`).join("") || "<span>No rentals recorded.</span>"}</div></article>
      <article class="metric-card"><span>Fleet status</span><div class="metric-list">${fleet.map((row) => `<div class="metric-row"><span>${roleName(field(row, "status"))}</span><strong>${field(row, "vehicles")}</strong></div>`).join("")}</div></article>`;
  } catch (error) {
    byId("dashboard-cards").innerHTML = `<div class="empty-state">${escapeHtml(error.message)}</div>`;
  }
}

function escapeHtml(value) {
  return String(value ?? "").replace(/[&<>"']/g, (character) => ({
    "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"
  })[character]);
}

function escapeAttr(value) {
  return escapeHtml(value).replace(/`/g, "&#96;");
}

boot();
