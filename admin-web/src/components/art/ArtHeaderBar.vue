<!-- Art Design Pro · layouts/art-header-bar · MIT · public/art-design-pro.LICENSE.txt -->
<template>
  <header class="art-navbar">
    <div class="navbar-left"><slot name="left" /></div>
    <div class="navbar-right"><slot /></div>
  </header>
</template>
<style scoped>
.art-navbar, .navbar-left, .navbar-right { display: flex; align-items: center; gap: 10px; }
.art-navbar {
  flex: none; height: 63px; gap: 14px; justify-content: space-between;
  background: var(--default-box-color); border-bottom: 1px solid var(--art-card-border);
  padding: 0 var(--space); user-select: none;
}
.navbar-left { min-width: 0; }
.navbar-right { flex: none; }
@media (max-width:900px) {
  .art-navbar { height: 54px; padding: 0 12px; gap: 4px; }
  .navbar-left, .navbar-right { gap: 2px; }
}
@media (max-width:400px) { .art-navbar { padding: 0 6px; } }
</style>
