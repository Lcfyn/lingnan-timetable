/* 岭师助手官网 —— 少量原生脚本：移动端导航、滚动显现、截图轨道、年份。 */
(function () {
  "use strict";

  var root = document.documentElement;
  root.classList.add("js");

  var reduceMotion = window.matchMedia
    ? window.matchMedia("(prefers-reduced-motion: reduce)").matches
    : false;

  /* 顶部导航：吸顶阴影与移动端菜单 ------------------------------------- */
  var header = document.querySelector(".site-header");
  var toggle = document.querySelector(".nav-toggle");
  var nav = document.getElementById("primary-nav");
  var desktop = window.matchMedia
    ? window.matchMedia("(min-width: 861px)")
    : null;

  if (header) {
    var updateHeader = function () {
      header.classList.toggle("is-scrolled", window.scrollY > 12);
    };
    window.addEventListener("scroll", updateHeader, { passive: true });
    updateHeader();
  }

  if (header && toggle && nav) {
    var closeNav = function (restoreFocus) {
      if (!header.classList.contains("nav-open")) return;
      header.classList.remove("nav-open");
      toggle.setAttribute("aria-expanded", "false");
      toggle.setAttribute("aria-label", "打开导航菜单");
      if (restoreFocus) toggle.focus();
    };
    var openNav = function () {
      header.classList.add("nav-open");
      toggle.setAttribute("aria-expanded", "true");
      toggle.setAttribute("aria-label", "关闭导航菜单");
    };

    toggle.addEventListener("click", function (event) {
      event.stopPropagation();
      if (header.classList.contains("nav-open")) {
        closeNav(false);
      } else {
        openNav();
      }
    });

    nav.addEventListener("click", function (event) {
      if (event.target.closest("a")) closeNav(false);
    });

    document.addEventListener("click", function (event) {
      if (header.classList.contains("nav-open") && !header.contains(event.target)) {
        closeNav(false);
      }
    });

    document.addEventListener("keydown", function (event) {
      if (event.key === "Escape") closeNav(true);
    });

    if (desktop) {
      var onDesktop = function (event) {
        if (event.matches) closeNav(false);
      };
      if (typeof desktop.addEventListener === "function") {
        desktop.addEventListener("change", onDesktop);
      } else if (typeof desktop.addListener === "function") {
        desktop.addListener(onDesktop);
      }
    }
  }

  /* 进入视口时轻轻上浮 --------------------------------------------------- */
  var revealItems = Array.prototype.slice.call(document.querySelectorAll("[data-reveal]"));
  var revealOne = function (el) {
    if (el.classList.contains("is-visible")) return;
    el.classList.add("is-visible");
    if (reduceMotion || typeof el.animate !== "function") return;
    var delay = parseInt(el.getAttribute("data-reveal-delay") || "0", 10) || 0;
    el.animate(
      [
        { opacity: 0, transform: "translateY(22px)" },
        { opacity: 1, transform: "translateY(0)" }
      ],
      {
        duration: 680,
        delay: delay,
        easing: "cubic-bezier(0.2, 0.8, 0.2, 1)",
        fill: "backwards"
      }
    );
  };

  if (!("IntersectionObserver" in window) || reduceMotion) {
    revealItems.forEach(revealOne);
  } else {
    var observer = new IntersectionObserver(
      function (entries) {
        entries.forEach(function (entry) {
          if (entry.isIntersecting) {
            revealOne(entry.target);
            observer.unobserve(entry.target);
          }
        });
      },
      { threshold: 0.08, rootMargin: "0px 0px -5% 0px" }
    );
    revealItems.forEach(function (el) {
      observer.observe(el);
    });
  }

  /* 截图轨道：左右翻页按钮 + 滚动状态 --------------------------------- */
  var rail = document.getElementById("shotRail");
  var prev = document.getElementById("railPrev");
  var next = document.getElementById("railNext");

  if (rail && prev && next) {
    var raf = 0;
    var updateRail = function () {
      raf = 0;
      var max = Math.max(0, rail.scrollWidth - rail.clientWidth);
      prev.disabled = rail.scrollLeft <= 4;
      next.disabled = rail.scrollLeft >= max - 4;
    };
    var scheduleRailUpdate = function () {
      if (!raf) raf = window.requestAnimationFrame(updateRail);
    };
    var railStep = function () {
      var card = rail.querySelector(".shot");
      if (!card) return 290;
      var styles = window.getComputedStyle(rail);
      var gap = parseFloat(styles.columnGap || styles.gap || "22") || 0;
      return card.getBoundingClientRect().width + gap;
    };
    var scrollRail = function (direction) {
      rail.scrollBy({
        left: railStep() * direction,
        behavior: reduceMotion ? "auto" : "smooth"
      });
    };

    prev.addEventListener("click", function () {
      scrollRail(-1);
    });
    next.addEventListener("click", function () {
      scrollRail(1);
    });
    rail.addEventListener("scroll", scheduleRailUpdate, { passive: true });
    window.addEventListener("resize", scheduleRailUpdate);
    window.requestAnimationFrame(updateRail);
  }

  /* 页脚年份 ------------------------------------------------------------- */
  var year = document.getElementById("year");
  if (year) year.textContent = String(new Date().getFullYear());
})();
