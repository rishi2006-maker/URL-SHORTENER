/* =============================================
   Backend Performance Best Practices — Scripts
   Scroll animations, counters, nav, back-to-top
   ============================================= */

document.addEventListener('DOMContentLoaded', () => {
  // --- Scroll-based section reveal ---
  const sections = document.querySelectorAll('.section');
  const sectionObserver = new IntersectionObserver(
    (entries) => {
      entries.forEach((entry) => {
        if (entry.isIntersecting) {
          entry.target.classList.add('visible');
        }
      });
    },
    { threshold: 0.08, rootMargin: '0px 0px -60px 0px' }
  );
  sections.forEach((s) => sectionObserver.observe(s));

  // --- Active nav link highlighting ---
  const navLinks = document.querySelectorAll('.nav-links a');
  const navSections = Array.from(sections);

  function updateActiveNav() {
    const scrollY = window.scrollY + 120;
    let currentId = '';

    navSections.forEach((section) => {
      if (section.offsetTop <= scrollY) {
        currentId = section.id;
      }
    });

    navLinks.forEach((link) => {
      link.classList.toggle('active', link.getAttribute('href') === `#${currentId}`);
    });
  }

  // --- Scroll progress indicator ---
  const scrollIndicator = document.getElementById('scroll-indicator');
  const navbar = document.getElementById('main-nav');

  function updateScrollProgress() {
    const scrollTop = window.scrollY;
    const docHeight = document.documentElement.scrollHeight - window.innerHeight;
    const progress = docHeight > 0 ? (scrollTop / docHeight) * 100 : 0;
    scrollIndicator.style.width = `${progress}%`;

    // Navbar solid background on scroll
    navbar.classList.toggle('scrolled', scrollTop > 50);
  }

  // --- Back to top ---
  const backToTop = document.getElementById('back-to-top');

  function updateBackToTop() {
    backToTop.classList.toggle('visible', window.scrollY > 600);
  }

  backToTop.addEventListener('click', () => {
    window.scrollTo({ top: 0, behavior: 'smooth' });
  });

  // --- Combined scroll handler ---
  let ticking = false;
  window.addEventListener('scroll', () => {
    if (!ticking) {
      requestAnimationFrame(() => {
        updateActiveNav();
        updateScrollProgress();
        updateBackToTop();
        ticking = false;
      });
      ticking = true;
    }
  });

  // --- Mobile nav toggle ---
  const navToggle = document.getElementById('nav-toggle');
  const navLinksContainer = document.getElementById('nav-links');

  navToggle.addEventListener('click', () => {
    navLinksContainer.classList.toggle('open');
  });

  navLinksContainer.querySelectorAll('a').forEach((link) => {
    link.addEventListener('click', () => {
      navLinksContainer.classList.remove('open');
    });
  });

  // --- Animated counter on hero stats ---
  const statNumbers = document.querySelectorAll('.stat-number');
  let countersAnimated = false;

  const counterObserver = new IntersectionObserver(
    (entries) => {
      entries.forEach((entry) => {
        if (entry.isIntersecting && !countersAnimated) {
          countersAnimated = true;
          animateCounters();
        }
      });
    },
    { threshold: 0.5 }
  );

  const heroStats = document.querySelector('.hero-stats');
  if (heroStats) counterObserver.observe(heroStats);

  function animateCounters() {
    statNumbers.forEach((el) => {
      const target = parseInt(el.dataset.target, 10);
      const duration = 1800;
      const startTime = performance.now();

      function update(currentTime) {
        const elapsed = currentTime - startTime;
        const progress = Math.min(elapsed / duration, 1);

        // Ease-out quart
        const eased = 1 - Math.pow(1 - progress, 4);
        const current = Math.round(eased * target);

        el.textContent = current;

        if (progress < 1) {
          requestAnimationFrame(update);
        } else {
          // Add a "+" suffix for the 100 stat
          if (target === 100) el.textContent = `${target}%`;
        }
      }

      requestAnimationFrame(update);
    });
  }

  // --- Card stagger animation on scroll ---
  const cards = document.querySelectorAll('.card');
  const cardObserver = new IntersectionObserver(
    (entries) => {
      entries.forEach((entry, index) => {
        if (entry.isIntersecting) {
          // Stagger cards within the same section
          const parent = entry.target.closest('.cards-grid');
          if (parent) {
            const siblings = Array.from(parent.querySelectorAll('.card'));
            const i = siblings.indexOf(entry.target);
            entry.target.style.transitionDelay = `${i * 80}ms`;
          }
          entry.target.style.opacity = '1';
          entry.target.style.transform = 'translateY(0)';
          cardObserver.unobserve(entry.target);
        }
      });
    },
    { threshold: 0.1, rootMargin: '0px 0px -30px 0px' }
  );

  cards.forEach((card) => {
    card.style.opacity = '0';
    card.style.transform = 'translateY(20px)';
    card.style.transition = 'opacity 0.5s cubic-bezier(0.4,0,0.2,1), transform 0.5s cubic-bezier(0.4,0,0.2,1)';
    cardObserver.observe(card);
  });

  // --- Initial calls ---
  updateScrollProgress();
  updateActiveNav();
  updateBackToTop();
});
