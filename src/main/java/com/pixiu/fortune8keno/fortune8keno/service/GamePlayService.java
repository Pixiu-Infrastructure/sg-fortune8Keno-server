package com.pixiu.fortune8keno.fortune8keno.service;


import com.pixiu.fortune8keno.fortune8keno.config.GameConfigService;
import com.pixiu.fortune8keno.fortune8keno.dto.play.PlayRequest;
import com.pixiu.fortune8keno.fortune8keno.play.Command;
import com.pixiu.fortune8keno.fortune8keno.play.CommandHandler;
import com.pixiu.fortune8keno.fortune8keno.play.PlayRequestParameters;
import com.pixiu.fortune8keno.fortune8keno.play.spin.Rigging;
import com.pixiu.fortune8keno.fortune8keno.results.SpinResult;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

@Component
@AllArgsConstructor
public class GamePlayService {


    private final GameConfigService gameConfigService;
    private final Command command;


    public SpinResult play(PlayRequest playRequest, BigDecimal rtpVariant) {
        // The spec sends "start" but "COLLECT" in the engine collect sample: accept any case.
        String action = normalizeAction(playRequest);
        CommandHandler commandHandler = command.getGameHandler(action);
//        PlayerState playerState = playRequest.getState();
        PlayRequestParameters parameters = PlayRequestParameters.builder()
                .stake(getStake(playRequest))
                .selectedNumbers(getSelectedNumbers(playRequest))
                .gameConfiguration(gameConfigService.getConfig(rtpVariant))
                .action(action)
                .state(playRequest.getState())
                .buyBonusCommand(command.isBuyBonusCommand(action))
                .command(playRequest.getCommand())
                .rigging(Rigging.extract(playRequest.getContext(),
                        playRequest.getCommand() == null ? null : playRequest.getCommand().getExtraParameters()))
                .build();
        
        return commandHandler.play(parameters);
    }

    private String normalizeAction(PlayRequest playRequest) {
        if (playRequest.getCommand() == null || playRequest.getCommand().getAction() == null) {
            return Command.EMPTY;
        }
        return playRequest.getCommand().getAction().trim().toLowerCase(Locale.ROOT);
    }

    private BigDecimal getStake(PlayRequest playRequest) {

//        if(isBuyBonusCommand){
//            int ratioToDivide = Command.getBuyBonusRatio(playRequest.getCommand());
//            return new Stake()
//                    .setCoinBet(playRequest.getStakeValue().getCoinBet())
//                    .setCurrency(playRequest.getStakeValue().getCurrency())
//                    .setCashBet(playRequest.getStakeAmount().divide(BigDecimal.valueOf(ratioToDivide), MathConstant.defaultMathContext));
//        }

        return playRequest.getStakeAmount();
    }

    private Set<Integer> getSelectedNumbers(PlayRequest playRequest){
        if(playRequest.getCommand() == null || playRequest.getCommand().getSelectedNumbers() == null){
            return new HashSet<>();
        }
        return playRequest.getCommand().getSelectedNumbers();
    }



}
