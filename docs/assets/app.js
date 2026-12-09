(function () {
  'use strict';

  // 1. Mobile Navigation Drawer
  var toggleBtn = document.getElementById('menuToggle');
  var drawer = document.getElementById('mobileDrawer');
  if (toggleBtn && drawer) {
    toggleBtn.addEventListener('click', function () {
      var isOpen = drawer.classList.toggle('open');
      toggleBtn.setAttribute('aria-expanded', String(isOpen));
    });
    drawer.querySelectorAll('a').forEach(function (link) {
      link.addEventListener('click', function () {
        drawer.classList.remove('open');
        toggleBtn.setAttribute('aria-expanded', 'false');
      });
    });
  }

  // 2. FAQ Accordion
  document.querySelectorAll('.faq-trigger').forEach(function (btn) {
    btn.addEventListener('click', function () {
      var item = btn.closest('.faq-item');
      if (!item) return;
      var willOpen = !item.classList.contains('open');
      document.querySelectorAll('.faq-item.open').forEach(function (openItem) {
        openItem.classList.remove('open');
        var t = openItem.querySelector('.faq-trigger');
        if (t) t.setAttribute('aria-expanded', 'false');
      });
      if (willOpen) {
        item.classList.add('open');
        btn.setAttribute('aria-expanded', 'true');
      }
    });
  });

  // 3. Interactive Word-by-Word Quran Follow Simulation (Hero Mockup)
  var words = Array.prototype.slice.call(document.querySelectorAll('.mushaf-word'));
  var mealBox = document.getElementById('demoMealText');
  var playBtn = document.getElementById('demoPlayBtn');
  var playLabel = document.getElementById('demoPlayLabel');
  var playIcon = document.getElementById('demoPlayIcon');

  if (words.length > 0 && playBtn) {
    var meals = {
      '1': '1. Rahmân ve Rahîm olan Allah’ın adıyla.',
      '2': '2. Hamd, âlemlerin Rabbi Allah’a mahsustur.',
      '3': '3. O, Rahmân’dır ve Rahîm’dir.',
      '4': '4. Din (hesap ve ceza) gününün sahibidir.'
    };

    var currentIndex = 0;
    var isPlaying = false;
    var timerId = null;

    var PLAY_SVG = '<polygon points="6 4 20 12 6 20 6 4" fill="currentColor"/>';
    var STOP_SVG = '<rect x="6" y="6" width="12" height="12" rx="2" fill="currentColor"/>';

    function setActiveWord(index) {
      words.forEach(function (w) { w.classList.remove('active'); });
      currentIndex = index % words.length;
      var target = words[currentIndex];
      target.classList.add('active');
      var ayahId = target.getAttribute('data-ayah') || '1';
      if (mealBox && meals[ayahId]) {
        mealBox.textContent = meals[ayahId];
      }
    }

    function updateButton() {
      playBtn.classList.toggle('playing', isPlaying);
      playBtn.setAttribute('aria-pressed', String(isPlaying));
      if (playLabel) playLabel.textContent = isPlaying ? 'Durdur' : 'Canlı Önizle';
      if (playIcon) playIcon.innerHTML = isPlaying ? STOP_SVG : PLAY_SVG;
    }

    function startSim() {
      if (isPlaying) return;
      isPlaying = true;
      updateButton();
      timerId = window.setInterval(function () {
        setActiveWord(currentIndex + 1);
      }, 650);
    }

    function stopSim() {
      isPlaying = false;
      if (timerId !== null) {
        window.clearInterval(timerId);
        timerId = null;
      }
      updateButton();
    }

    playBtn.addEventListener('click', function () {
      if (isPlaying) stopSim();
      else startSim();
    });

    words.forEach(function (word, idx) {
      word.addEventListener('click', function () {
        setActiveWord(idx);
      });
    });

    // Initialize at first word; auto-advance gently unless reduced motion is requested
    setActiveWord(0);
    var prefersReduced = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    if (!prefersReduced) {
      startSim();
    }
  }
})();
