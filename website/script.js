// TwinTake site — nav, reveal-on-scroll, gallery, hero tilt. No dependencies.
(function () {
  'use strict';
  var reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches;

  // Sticky nav state
  var nav = document.getElementById('nav');
  var onScroll = function () { nav.classList.toggle('scrolled', window.scrollY > 12); };
  window.addEventListener('scroll', onScroll, { passive: true });
  onScroll();

  // Mobile menu
  var menuBtn = document.getElementById('menuBtn');
  var links = document.getElementById('navLinks');
  menuBtn.addEventListener('click', function () {
    var open = links.classList.toggle('open');
    menuBtn.setAttribute('aria-expanded', String(open));
  });
  links.addEventListener('click', function (e) {
    if (e.target.closest('a')) { links.classList.remove('open'); menuBtn.setAttribute('aria-expanded', 'false'); }
  });

  // Reveal on scroll
  var revealEls = document.querySelectorAll('.reveal');
  if ('IntersectionObserver' in window && !reduce) {
    var io = new IntersectionObserver(function (entries) {
      entries.forEach(function (en) {
        if (en.isIntersecting) { en.target.classList.add('in'); io.unobserve(en.target); }
      });
    }, { threshold: 0.12, rootMargin: '0px 0px -6% 0px' });
    revealEls.forEach(function (el) { io.observe(el); });
  } else {
    revealEls.forEach(function (el) { el.classList.add('in'); });
  }

  // Gallery prev / next
  var gallery = document.getElementById('gallery');
  var step = function () {
    var shot = gallery.querySelector('.shot');
    return shot ? shot.getBoundingClientRect().width + 26 : 300;
  };
  document.getElementById('galPrev').addEventListener('click', function () {
    gallery.scrollBy({ left: -step(), behavior: reduce ? 'auto' : 'smooth' });
  });
  document.getElementById('galNext').addEventListener('click', function () {
    gallery.scrollBy({ left: step(), behavior: reduce ? 'auto' : 'smooth' });
  });
  gallery.addEventListener('keydown', function (e) {
    if (e.key === 'ArrowRight') { e.preventDefault(); gallery.scrollBy({ left: step(), behavior: 'smooth' }); }
    if (e.key === 'ArrowLeft') { e.preventDefault(); gallery.scrollBy({ left: -step(), behavior: 'smooth' }); }
  });

  // Hero tilt (fine pointers only)
  var stage = document.getElementById('heroStage');
  if (stage && !reduce && window.matchMedia('(pointer: fine)').matches) {
    var p = stage.querySelector('.device-p'), l = stage.querySelector('.device-p2');
    stage.addEventListener('pointermove', function (e) {
      var r = stage.getBoundingClientRect();
      var x = (e.clientX - r.left) / r.width - 0.5;
      var y = (e.clientY - r.top) / r.height - 0.5;
      p.style.transform = 'rotate(' + (3 - x * 3) + 'deg) translate(' + (x * 10) + 'px,' + (y * 8) + 'px)';
      l.style.transform = 'rotate(' + (-5 - x * 2) + 'deg) translate(' + (x * -14) + 'px,' + (y * -6) + 'px)';
    });
    stage.addEventListener('pointerleave', function () { p.style.transform = ''; l.style.transform = ''; });
  }

  // Footer year
  document.getElementById('year').textContent = String(new Date().getFullYear());
})();
