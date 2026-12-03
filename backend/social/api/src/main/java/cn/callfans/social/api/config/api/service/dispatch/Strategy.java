package cn.callfans.social.api.config.api.service.dispatch;

public interface Strategy {

    void execute(StrategyContext context);
}
